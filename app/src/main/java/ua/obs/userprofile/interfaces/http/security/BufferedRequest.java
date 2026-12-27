package ua.obs.userprofile.interfaces.http.security;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** A request whose bounded body was already read, so a chunked upload cannot exceed the limit downstream. */
final class BufferedRequest extends HttpServletRequestWrapper {
    private final byte[] bytes;

    BufferedRequest(HttpServletRequest request, byte[] bytes) {
        super(request);
        this.bytes = bytes;
    }

    @Override public ServletInputStream getInputStream() {
        var stream = new ByteArrayInputStream(bytes);
        return new ServletInputStream() {
            @Override public int read() {
                return stream.read();
            }

            @Override public int read(byte[] buffer, int offset, int length) {
                return stream.read(buffer, offset, length);
            }

            @Override public boolean isFinished() {
                return stream.available() == 0;
            }

            @Override public boolean isReady() {
                return true;
            }

            @Override public void setReadListener(ReadListener listener) {
                throw new IllegalStateException("Synchronous request");
            }
        };
    }

    @Override public BufferedReader getReader() {
        return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
    }
}
