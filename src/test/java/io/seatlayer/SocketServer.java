package io.seatlayer;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

/** Answers request n with {@code answer(n)}; null or a cut answer drops the connection. */
final class SocketServer implements AutoCloseable {

    static final byte[] WHOLE = ascii("HTTP/1.1 200 OK\r\nContent-Length: 13\r\n\r\n{\"events\":[]}");
    static final byte[] CUT = ascii("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\n{\"events\":");

    static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private final ServerSocket listener;
    private final IntFunction<byte[]> answer;
    private final List<String> arrived = new ArrayList<>();

    SocketServer(IntFunction<byte[]> answer) throws IOException {
        this.answer = answer;
        this.listener = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        daemon(this::accept);
    }

    SeatLayer.Builder builder() {
        return SeatLayer.builder()
                .secretKey("sk_test_abc")
                .baseUrl("http://127.0.0.1:" + listener.getLocalPort());
    }

    SeatLayer client() {
        return builder().build();
    }

    /** {@code "<connection number> <METHOD> <path>"} for every request that arrived. */
    synchronized List<String> arrived() {
        return List.copyOf(arrived);
    }

    private synchronized byte[] record(String request) {
        arrived.add(request);
        return answer.apply(arrived.size());
    }

    private static void daemon(Runnable work) {
        Thread thread = new Thread(work);
        thread.setDaemon(true);
        thread.start();
    }

    private void accept() {
        for (int number = 1; ; number++) {
            try {
                Socket connection = listener.accept();
                int id = number;
                daemon(() -> serve(connection, id));
            } catch (IOException closed) {
                return;
            }
        }
    }

    private void serve(Socket connection, int number) {
        try (connection;
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                int length = 0;
                for (String header = reader.readLine(); !header.isEmpty(); header = reader.readLine()) {
                    if (header.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) {
                        length = Integer.parseInt(header.substring(15).trim());
                    }
                }
                for (int read = 0; read < length; read++) {
                    reader.read();
                }
                byte[] reply = record(number + " " + line.substring(0, line.lastIndexOf(' ')));
                if (reply == null) {
                    return;
                }
                connection.getOutputStream().write(reply);
                if (reply == CUT) {
                    return;
                }
            }
        } catch (IOException ignored) {
            // The client went away: the test is over.
        }
    }

    @Override
    public void close() throws IOException {
        listener.close();
    }
}
