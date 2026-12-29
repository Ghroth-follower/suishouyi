package app.suishouyi;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.SocketTimeoutException;
import java.net.URL;

/** One request, which another thread may cancel. */
final class Http {
    private static final int CONNECT_MS = 8000;
    private static final int LONGEST = 1 << 22;
    static final String AGENT = "Suishouyi/" + BuildConfig.VERSION_NAME;

    interface Reader<T> {
        T read(int status, byte[] body) throws Failure;
    }

    private HttpURLConnection connection;
    private boolean cancelled;
    private boolean finished;

    <T> T ask(Service.Outgoing out, int millis, Reader<T> reader) throws Failure {
        for (int i = 0; i < out.key.length(); i++) {
            if (out.key.charAt(i) <= ' ' || out.key.charAt(i) > '~') {
                throw new Failure(Failure.Why.SETUP, 0, "密钥里有空格或中文等不能用的字符，请重新粘贴");
            }
        }
        long end = System.nanoTime() + millis * 1_000_000L;
        try {
            URL url = new URL(out.url);
            HttpURLConnection connection = (HttpURLConnection)
                    (out.nearby ? url.openConnection(Proxy.NO_PROXY) : url.openConnection());
            synchronized (this) {
                if (cancelled) throw new Failure(Failure.Why.TIMEOUT);
                this.connection = connection;
            }
            connection.setConnectTimeout(Math.min(CONNECT_MS, millis));
            connection.setReadTimeout(millis);
            // A key never follows to another address
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", AGENT);
            if (!out.key.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + out.key);
            if (out.body != null) {
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", out.type);
                connection.setDoOutput(true);
                try (OutputStream stream = connection.getOutputStream()) {
                    stream.write(out.body);
                }
            }
            int status = connection.getResponseCode();
            InputStream stream = status < 400 ? connection.getInputStream() : connection.getErrorStream();
            return reader.read(status, stream == null ? new byte[0] : read(stream, end));
        } catch (SocketTimeoutException late) {
            throw new Failure(Failure.Why.TIMEOUT);
        } catch (IOException broken) {
            throw new Failure(Failure.Why.NETWORK, 0, String.valueOf(broken.getMessage()));
        } finally {
            synchronized (this) {
                finished = true;
            }
        }
    }

    /** Blocks until the connection is closed, so not for the main thread. */
    void cancel() {
        HttpURLConnection open;
        synchronized (this) {
            cancelled = true;
            open = finished ? null : connection;
        }
        if (open != null) open.disconnect();
    }

    private static byte[] read(InputStream stream, long end) throws IOException {
        // Closing it only after the end keeps the connection for the next line
        try (InputStream in = stream) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int read; (read = in.read(buffer)) >= 0; ) {
                body.write(buffer, 0, read);
                if (body.size() > LONGEST) throw new IOException("answer too long");
                if (System.nanoTime() > end) throw new SocketTimeoutException();
            }
            return body.toByteArray();
        }
    }
}
