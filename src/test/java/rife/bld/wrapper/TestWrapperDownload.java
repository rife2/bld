/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.wrapper;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.Random;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class TestWrapperDownload {
    private static final byte[] JAR = new byte[200_000];

    static {
        new Random(1).nextBytes(JAR);
    }

    @TempDir
    File dir_;

    private HttpServer server_;
    private ExecutorService executor_;
    private File file_;

    @BeforeEach
    void startServer()
    throws IOException {
        file_ = new File(dir_, "bld-1.0.0.jar");
        executor_ = Executors.newCachedThreadPool();
        server_ = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server_.setExecutor(executor_);
        server_.start();
    }

    @AfterEach
    void stopServer() {
        server_.stop(0);
        executor_.shutdownNow();
    }

    private void download(int attempts)
    throws IOException {
        var url = "http://" + server_.getAddress().getAddress().getHostAddress() + ":" + server_.getAddress().getPort() + "/bld.jar";
        Wrapper.downloadDistribution(file_, url, attempts, 0);
    }

    private static void sendFirstHalf(HttpExchange exchange)
    throws IOException {
        exchange.sendResponseHeaders(200, JAR.length);
        exchange.getResponseBody().write(JAR, 0, JAR.length / 2);
        exchange.getResponseBody().flush();
    }

    private static void sendSecondHalf(HttpExchange exchange)
    throws IOException {
        exchange.getResponseBody().write(JAR, JAR.length / 2, JAR.length - JAR.length / 2);
        exchange.close();
    }

    @Test
    void testTheFileOnlyExistsWhenItIsComplete()
    throws Exception {
        var half_sent = new CountDownLatch(1);
        var proceed = new CountDownLatch(1);
        server_.createContext("/", exchange -> {
            sendFirstHalf(exchange);
            half_sent.countDown();
            try {
                proceed.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            sendSecondHalf(exchange);
        });

        var download = executor_.submit(() -> {
            download(1);
            return null;
        });
        assertTrue(half_sent.await(10, TimeUnit.SECONDS));

        // wait until the first half is being written
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (dir_.list().length == 0 && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        assertEquals(1, dir_.list().length);
        assertFalse(file_.exists());

        proceed.countDown();
        download.get(10, TimeUnit.SECONDS);
        assertArrayEquals(JAR, Files.readAllBytes(file_.toPath()));
        assertArrayEquals(new String[]{file_.getName()}, dir_.list());
    }

    @Test
    void testAResponseThatIsCutShortIsNotKept() {
        server_.createContext("/", exchange -> {
            sendFirstHalf(exchange);
            exchange.close();
        });

        assertThrows(IOException.class, () -> download(1));
        assertEquals(0, dir_.list().length);
    }

    @Test
    void testAResponseThatIsCutShortIsRetried()
    throws Exception {
        var requests = new AtomicInteger();
        server_.createContext("/", exchange -> {
            sendFirstHalf(exchange);
            if (requests.incrementAndGet() == 1) {
                exchange.close();
            } else {
                sendSecondHalf(exchange);
            }
        });

        download(2);
        assertEquals(2, requests.get());
        assertArrayEquals(JAR, Files.readAllBytes(file_.toPath()));
        assertArrayEquals(new String[]{file_.getName()}, dir_.list());
    }

    @Test
    void testAnIncompleteFileOfAnotherBuildIsReplaced()
    throws Exception {
        server_.createContext("/", exchange -> {
            sendFirstHalf(exchange);
            Files.write(file_.toPath(), new byte[]{1, 2, 3});
            sendSecondHalf(exchange);
        });

        download(1);
        assertArrayEquals(JAR, Files.readAllBytes(file_.toPath()));
        assertArrayEquals(new String[]{file_.getName()}, dir_.list());
    }

    @Test
    void testWhatCantBeReplacedIsKept()
    throws Exception {
        // a directory with a file in it can't be replaced on any system, like
        // a jar that is being used on Windows
        var content = new File(file_, "content");
        assertTrue(file_.mkdir());
        assertTrue(content.createNewFile());
        var requests = new AtomicInteger();
        server_.createContext("/", exchange -> {
            requests.incrementAndGet();
            sendFirstHalf(exchange);
            sendSecondHalf(exchange);
        });

        download(2);
        assertEquals(1, requests.get());
        assertTrue(content.exists());
        assertArrayEquals(new String[]{file_.getName()}, dir_.list());
    }

    @Test
    void testFailingToCreateTheFileIsNotRetried() {
        file_ = new File(new File(dir_, "missing"), "bld-1.0.0.jar");

        var errors = new ByteArrayOutputStream();
        var original = System.err;
        System.setErr(new PrintStream(errors, true));
        try {
            assertThrows(IOException.class, () -> download(3));
        } finally {
            System.setErr(original);
        }
        assertTrue(errors.toString().contains("Failed to create file"), errors.toString());
        assertFalse(errors.toString().contains("retrying"), errors.toString());
    }

    @Test
    void testAMissingFileLeavesNothingBehind() {
        server_.createContext("/", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });

        assertThrows(FileNotFoundException.class, () -> download(3));
        assertEquals(0, dir_.list().length);
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void testTheFileHasTheUsualPermissions()
    throws Exception {
        server_.createContext("/", exchange -> {
            sendFirstHalf(exchange);
            sendSecondHalf(exchange);
        });

        download(1);
        var usual = Files.createFile(new File(dir_, "usual").toPath());
        assertEquals(Files.getPosixFilePermissions(usual), Files.getPosixFilePermissions(file_.toPath()));
    }
}
