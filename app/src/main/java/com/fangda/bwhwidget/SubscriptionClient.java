package com.fangda.bwhwidget;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.time.Instant;

final class SubscriptionClient {
    private static final int MAX_REDIRECTS = 3;

    interface ConnectionFactory {
        HttpURLConnection open(URL url) throws IOException;
    }

    static final class MissingQuota extends IOException { }

    private SubscriptionClient() { }

    static Snapshot fetch(URL url, ConnectionFactory connections) throws IOException {
        String method = "HEAD";
        int redirects = 0;
        while (true) {
            HttpURLConnection request = connections.open(url);
            try {
                request.setRequestMethod(method);
                request.setRequestProperty("User-Agent", "Clash-Quota-Widget");
                request.setInstanceFollowRedirects(false);
                request.setUseCaches(false);
                request.setConnectTimeout(8000);
                request.setReadTimeout(8000);

                int code = request.getResponseCode();
                if (isRedirect(code)) {
                    if (++redirects > MAX_REDIRECTS) {
                        throw new IOException("Too many subscription redirects");
                    }
                    url = redirectedUrl(url, request.getHeaderField("Location"));
                    continue;
                }

                String usage = code == 200 ? request.getHeaderField("subscription-userinfo") : null;
                boolean hasUsage = usage != null && !usage.isBlank();
                if (method.equals("HEAD") && (code == 405 || code == 501 || (code == 200 && !hasUsage))) {
                    method = "GET";
                    continue;
                }
                if (code != 200) {
                    throw new IOException("Unexpected subscription response");
                }
                if (!hasUsage) {
                    throw new MissingQuota();
                }
                return QuotaHeaders.parse(usage, request.getHeaderField(QuotaHeaders.RESET),
                        request.getHeaderField(QuotaHeaders.CYCLE_START), Instant.now().getEpochSecond());
            } finally {
                request.disconnect();
            }
        }
    }

    static URL validatedUrl(String address) throws IOException {
        try {
            URI uri = new URI(address);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null ||
                    uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
                throw new IOException("HTTPS subscription URL required");
            }
            return uri.toURL();
        } catch (java.net.URISyntaxException invalid) {
            throw new IOException("Invalid subscription URL");
        }
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static URL redirectedUrl(URL source, String location) throws IOException {
        if (location == null || location.isBlank()) {
            throw new IOException("Missing subscription redirect");
        }
        try {
            return validatedUrl(source.toURI().resolve(location).toString());
        } catch (java.net.URISyntaxException | IllegalArgumentException invalid) {
            throw new IOException("Invalid subscription redirect");
        }
    }
}
