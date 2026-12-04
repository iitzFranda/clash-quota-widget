package com.fangda.bwhwidget;

import org.junit.Test;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class SubscriptionClientTest {
    private static final String USAGE = "upload=3; download=9; total=50";
    private static final String EXAMPLE = "https://example.test/profile";

    @Test public void readsHeadersFromHeadWithoutMakingAnotherRequest() throws Exception {
        Reply head = new Reply(200, Map.of("subscription-userinfo", USAGE));
        Snapshot snapshot = fetch(new ArrayList<>(), head);
        assertEquals(12, snapshot.used);
        assertEquals(0, snapshot.expires);
        assertEquals(0, snapshot.reset);
        assertEquals("HEAD", head.getRequestMethod());
        assertTrue(head.closed);
    }

    @Test public void readsExplicitCycleBoundariesFromProvider() throws Exception {
        Reply head = new Reply(200, Map.of("subscription-userinfo", USAGE,
                "X-Subscription-Cycle-Start", "1880000000", "X-Subscription-Next-Reset", "1900000000"));
        Snapshot snapshot = fetch(new ArrayList<>(), head);
        assertEquals(1880000000L, snapshot.cycleStart);
        assertEquals(1900000000L, snapshot.reset);
    }

    @Test public void fallsBackToGetWhenHeadLacksHeadersOrIsUnsupported() throws Exception {
        for (int code : new int[]{200, 405, 501}) {
            Reply head = new Reply(code, Map.of());
            Reply get = new Reply(200, Map.of("subscription-userinfo", USAGE));
            assertEquals(12, fetch(new ArrayList<>(), head, get).used);
            assertEquals("HEAD", head.getRequestMethod());
            assertEquals("GET", get.getRequestMethod());
            assertTrue(head.closed && get.closed);
        }
    }

    @Test public void retainsHttpsWhenFollowingRedirects() throws Exception {
        Reply redirect = new Reply(302, Map.of("Location", "/new"));
        Reply head = new Reply(200, Map.of("subscription-userinfo", USAGE));
        List<String> visited = new ArrayList<>();
        fetch(visited, redirect, head);
        assertEquals(List.of(EXAMPLE, "https://example.test/new"), visited);
        assertThrows(IOException.class, () -> fetch(new ArrayList<>(),
                new Reply(302, Map.of("Location", "http://example.test/new"))));
    }

    @Test public void distinguishesMissingMetadataFromHttpFailure() throws Exception {
        assertThrows(SubscriptionClient.MissingQuota.class, () -> fetch(new ArrayList<>(),
                new Reply(200, Map.of()), new Reply(200, Map.of())));
        List<String> visited = new ArrayList<>();
        assertThrows(IOException.class, () -> fetch(visited, new Reply(403, Map.of())));
        assertEquals(1, visited.size());
    }

    private static Snapshot fetch(List<String> visited, Reply... replies) throws IOException {
        return SubscriptionClient.fetch(SubscriptionClient.validatedUrl(EXAMPLE), url -> {
            Reply next = replies[visited.size()];
            visited.add(url.toExternalForm());
            return next;
        });
    }

    private static final class Reply extends HttpURLConnection {
        private final int code;
        private final Map<String, String> headers;
        private boolean closed;

        Reply(int code, Map<String, String> headers) throws IOException {
            super(SubscriptionClient.validatedUrl(EXAMPLE));
            this.code = code;
            this.headers = headers;
        }

        @Override public int getResponseCode() { return code; }
        @Override public String getHeaderField(String name) { return headers.get(name); }
        @Override public void disconnect() { closed = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
    }
}
