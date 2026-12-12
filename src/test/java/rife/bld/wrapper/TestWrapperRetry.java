/*
 * Copyright 2001-2026 Geert Bevin (gbevin[remove] at uwyn dot com)
 * Licensed under the Apache License, Version 2.0 (the "License")
 */
package rife.bld.wrapper;

import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URL;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class TestWrapperRetry {
    @Test
    void testSucceedsWithoutRetry() throws Exception {
        var attempts = new AtomicInteger();
        var result = Wrapper.retryOnTransientIoIssues(() -> {
            attempts.incrementAndGet();
            return "ok";
        }, 3, 1);
        assertEquals("ok", result);
        assertEquals(1, attempts.get());
    }

    @Test
    void testRetriesTransientIoIssues() throws Exception {
        // the first two attempts fail with a transient issue, the third
        // succeeds
        var attempts = new AtomicInteger();
        var result = Wrapper.retryOnTransientIoIssues(() -> {
            if (attempts.incrementAndGet() < 3) {
                throw new IOException("Connection timed out");
            }
            return "ok";
        }, 3, 1);
        assertEquals("ok", result);
        assertEquals(3, attempts.get());
    }

    @Test
    void testThrowsAfterExhaustedAttempts() {
        var attempts = new AtomicInteger();
        var exception = assertThrows(IOException.class, () ->
            Wrapper.retryOnTransientIoIssues(() -> {
                attempts.incrementAndGet();
                throw new IOException("Connection timed out");
            }, 3, 1));
        assertEquals("Connection timed out", exception.getMessage());
        assertEquals(3, attempts.get());
    }

    @Test
    void testTheWaitsDoubleAndOutlastARateLimitBurst() {
        assertEquals(2000, Wrapper.retryDelay(2000, 1));
        assertEquals(4000, Wrapper.retryDelay(2000, 2));
        assertEquals(8000, Wrapper.retryDelay(2000, 3));
        assertEquals(16000, Wrapper.retryDelay(2000, 4));

        var total = 0L;
        for (var attempt = 1; attempt < Wrapper.DOWNLOAD_ATTEMPTS; ++attempt) {
            total += Wrapper.retryDelay(Wrapper.DOWNLOAD_RETRY_DELAY_MS, attempt);
        }
        assertEquals(30000, total, "the attempts of a download wait half a minute in all");
    }

    @Test
    void testTheLoopWaitsTheDelaysItPrints()
    throws Exception {
        // the delays it says it waits are the ones it asks retryDelay for,
        // which is the only thing that keeps that helper from being dead
        var err = new ByteArrayOutputStream();
        var original = System.err;
        try {
            System.setErr(new PrintStream(err));
            assertThrows(IOException.class, () ->
                Wrapper.retryOnTransientIoIssues(() -> {
                    throw new IOException("Server returned HTTP response code: 429");
                }, 5, 1));
        } finally {
            System.setErr(original);
        }

        assertEquals(List.of(
            "Download issue (Server returned HTTP response code: 429), retrying in 1ms ...",
            "Download issue (Server returned HTTP response code: 429), retrying in 2ms ...",
            "Download issue (Server returned HTTP response code: 429), retrying in 4ms ...",
            "Download issue (Server returned HTTP response code: 429), retrying in 8ms ..."),
            err.toString().lines().toList());
    }

    @Test
    void testTheWaitDoesntWrapAroundOnAnAbsurdNumberOfAttempts() {
        // shifting a long by 64 comes out as a single delay, which would wait
        // less the longer it went on
        assertEquals(2000L << 10, Wrapper.retryDelay(2000, 11));
        assertEquals(2000L << 10, Wrapper.retryDelay(2000, 64));
        assertEquals(2000L << 10, Wrapper.retryDelay(2000, 100));
    }

    @Test
    void testRetriesARateLimitedRepository()
    throws Exception {
        // the launcher turns 429 into a plain IOException, while it turns 404
        // and 410 into a FileNotFoundException, so only the first is retried
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new AtomicInteger();
        server.createContext("/bld.jar", exchange -> {
            var status = requests.incrementAndGet() < 3 ? 429 : 200;
            var body = "distribution".getBytes();
            exchange.sendResponseHeaders(status, status == 200 ? body.length : -1);
            if (status == 200) {
                try (var out = exchange.getResponseBody()) {
                    out.write(body);
                }
            }
            exchange.close();
        });
        server.start();
        try {
            var url = new URL("http://127.0.0.1:" + server.getAddress().getPort() + "/bld.jar");
            var content = Wrapper.retryOnTransientIoIssues(() -> {
                try (var in = url.openStream()) {
                    return new String(in.readAllBytes());
                }
            }, Wrapper.DOWNLOAD_ATTEMPTS, 1);

            assertEquals("distribution", content);
            assertEquals(3, requests.get(), "the two rate limited answers are retried");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void testDoesntRetryMissingResources() {
        // a 404 is not transient, retrying it would only slow down the
        // fallback paths that rely on a quick failure
        var attempts = new AtomicInteger();
        assertThrows(FileNotFoundException.class, () ->
            Wrapper.retryOnTransientIoIssues(() -> {
                attempts.incrementAndGet();
                throw new FileNotFoundException("http://localhost/absent");
            }, 3, 1));
        assertEquals(1, attempts.get());
    }
}
