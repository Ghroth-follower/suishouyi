package app.suishouyi;

import android.media.AudioRecord;

import org.robolectric.shadows.ShadowAudioRecord;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Stand-ins for a translation service, for a microphone and for VRChat. */
final class Fakes {
    /** A chat service on this machine. */
    static final class Chat implements Closeable {
        interface Reply {
            /**
             * Status and body, a space between. May take its time. Uploads come as a text of their
             * bytes, and what is only fetched as "GET" with its path.
             */
            String to(int number, Object request) throws Exception;
        }

        final List<Object> requests = Collections.synchronizedList(new ArrayList<>());
        final List<String> headers = Collections.synchronizedList(new ArrayList<>());
        volatile int aborted;
        private final ServerSocket server;

        Chat(Reply reply) throws IOException {
            server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            Thread accepting = new Thread(() -> {
                while (!server.isClosed()) {
                    try {
                        Socket socket = server.accept();
                        new Thread(() -> serve(socket, reply)).start();
                    } catch (IOException closed) {
                        return;
                    }
                }
            });
            accepting.setDaemon(true);
            accepting.start();
        }

        String base() {
            return "http://127.0.0.1:" + server.getLocalPort() + "/v1";
        }

        Service service() {
            return new Service(Service.Kind.CUSTOM, "", "model", base(), Collections.emptyMap());
        }

        /** What the model is told to translate in a request. */
        static String user(Object request) {
            return (String) Json.get(Json.array(Json.get(request, "messages")).get(1), "content");
        }

        static String answer(String text) {
            return "200 " + Json.write(Json.map("choices", Collections.singletonList(Json.map(
                    "message", Json.map("role", "assistant", "content", text), "finish_reason", "stop"))));
        }

        private void serve(Socket socket, Reply reply) {
            try (Socket open = socket) {
                InputStream in = open.getInputStream();
                while (true) {
                    String head = head(in);
                    if (head == null) return;
                    int length = 0;
                    for (String line : head.split("\r\n")) {
                        if (line.toLowerCase().startsWith("content-length:")) length = Integer.parseInt(line.substring(15).trim());
                    }
                    byte[] body = new byte[length];
                    for (int at = 0; at < length; ) at += in.read(body, at, length - at);
                    Object request = head.startsWith("GET ") ? head.substring(0, head.indexOf(" HTTP/"))
                            : head.contains("application/json") ? Json.parse(body)
                            : new String(body, StandardCharsets.ISO_8859_1);
                    int number;
                    synchronized (requests) {
                        number = requests.size();
                        requests.add(request);
                        headers.add(head);
                    }
                    String[] answer = reply.to(number, request).split(" ", 2);
                    byte[] text = answer[1].getBytes(StandardCharsets.UTF_8);
                    open.getOutputStream().write(("HTTP/1.1 " + answer[0] + " X\r\nContent-Type: application/json\r\nContent-Length: "
                            + text.length + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    open.getOutputStream().write(text);
                    open.getOutputStream().flush();
                }
            } catch (Exception gone) {
                aborted++;
            }
        }

        private static String head(InputStream in) throws IOException {
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            while (!head.toString("UTF-8").endsWith("\r\n\r\n")) {
                int next = in.read();
                if (next < 0) return null;
                head.write(next);
            }
            return head.toString("UTF-8");
        }

        @Override
        public void close() throws IOException {
            server.close();
        }
    }

    /** Hears a tone, much faster than in real time. */
    static final class Microphone implements ShadowAudioRecord.AudioRecordSource {
        volatile int loudness = 3000;
        volatile int faster = 10;
        volatile boolean broken;
        /** In bytes. */
        volatile int recorded;

        @Override
        public int readInByteArray(byte[] part, int offset, int length, boolean blocking) {
            if (broken) return AudioRecord.ERROR_DEAD_OBJECT;
            try {
                Thread.sleep(length * 1000L / Recording.SECOND / faster);
            } catch (InterruptedException stopped) {
                return AudioRecord.ERROR;
            }
            for (int i = 0; i + 1 < length; i += 2) {
                int sample = (int) (loudness * Math.sin((recorded + i) / 2 * 2 * Math.PI * 440 / Recording.RATE));
                part[offset + i] = (byte) sample;
                part[offset + i + 1] = (byte) (sample >> 8);
            }
            recorded += length;
            return length;
        }
    }

    /** VRChat's end of the chatbox: what arrived, and when. */
    static final class Vrchat implements Closeable {
        final List<String> heard = Collections.synchronizedList(new ArrayList<>());
        final List<Long> times = Collections.synchronizedList(new ArrayList<>());
        private final DatagramSocket socket;

        Vrchat() throws IOException {
            socket = new DatagramSocket(0);
            Thread listening = new Thread(() -> {
                byte[] buffer = new byte[4096];
                while (!socket.isClosed()) {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    try {
                        socket.receive(packet);
                    } catch (IOException closed) {
                        return;
                    }
                    times.add(System.nanoTime() / 1_000_000);
                    heard.add(read(buffer, packet.getLength()));
                }
            });
            listening.setDaemon(true);
            listening.start();
        }

        int port() {
            return socket.getLocalPort();
        }

        List<String> chatbox() {
            List<String> texts = new ArrayList<>();
            synchronized (heard) {
                for (String one : heard) if (one.startsWith("/chatbox/input ")) texts.add(one.substring(15));
            }
            return texts;
        }

        /** Waits until so many texts are in. */
        List<String> chatbox(int count, long millis) throws InterruptedException {
            long end = System.nanoTime() + millis * 1_000_000;
            while (chatbox().size() < count && System.nanoTime() < end) Thread.sleep(10);
            return chatbox();
        }

        /** Address and arguments. The flags of a chatbox text have to be "send now, no sound". */
        static String read(byte[] packet, int length) {
            int[] at = {0};
            String address = string(packet, at);
            String types = string(packet, at);
            String text = "";
            for (char type : types.substring(1).toCharArray()) {
                if (type == 's') text += string(packet, at);
                else if (type != 'T' && type != 'F') throw new AssertionError(types);
            }
            if (at[0] != length || length % 4 != 0) throw new AssertionError("length " + length);
            if (address.equals("/chatbox/input") && types.equals(",sTF")) return address + " " + text;
            if (address.equals("/chatbox/typing")) return address + " " + types.equals(",T");
            throw new AssertionError(address + types);
        }

        private static String string(byte[] packet, int[] at) {
            int end = at[0];
            while (packet[end] != 0) end++;
            String text = new String(packet, at[0], end - at[0], StandardCharsets.UTF_8);
            at[0] = end / 4 * 4 + 4;
            return text;
        }

        @Override
        public void close() {
            socket.close();
        }
    }

    /** Keeps tests in other processes from answering each other's questions. */
    static class Network implements Closeable {
        private final RandomAccessFile file = new RandomAccessFile(
                new File(System.getProperty("java.io.tmpdir"), "suishouyi-mdns.lock"), "rw");
        private final FileLock lock = file.getChannel().lock();

        Network() throws IOException {
        }

        @Override
        public void close() throws IOException {
            lock.release();
            file.close();
        }
    }

    /** VRChat announcing itself to whoever asks. */
    static final class Mdns extends Network {
        private final MulticastSocket pc = new MulticastSocket(null);

        /** Direct answers go to whoever asked from a port of its own, the others to everybody. */
        Mdns(int port, boolean direct) throws IOException {
            InetAddress group = InetAddress.getByName("224.0.0.251");
            pc.setReuseAddress(true);
            pc.bind(new InetSocketAddress(5353));
            for (NetworkInterface one : Discovery.interfaces()) pc.joinGroup(new InetSocketAddress(group, 5353), one);
            Thread answering = new Thread(() -> {
                byte[] buffer = new byte[2000];
                byte[] answer = announce("VRChat-Client-A1B2C3", "_osc._udp", port, 120);
                while (!pc.isClosed()) {
                    try {
                        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                        pc.receive(packet);
                        if ((buffer[2] & 0x80) != 0) continue;
                        if (!direct) pc.send(new DatagramPacket(answer, answer.length, group, 5353));
                        else if (packet.getPort() != 5353) pc.send(new DatagramPacket(answer, answer.length, packet.getSocketAddress()));
                    } catch (IOException closed) {
                        return;
                    }
                }
            });
            answering.setDaemon(true);
            answering.start();
        }

        @Override
        public void close() throws IOException {
            pc.close();
            super.close();
        }

        private static void number(ByteArrayOutputStream out, long value, int bytes) {
            for (int i = bytes - 1; i >= 0; i--) out.write((int) (value >> 8 * i));
        }

        private static void name(ByteArrayOutputStream out, String name) {
            for (String label : name.split("\\.")) {
                byte[] bytes = label.getBytes(StandardCharsets.UTF_8);
                out.write(bytes.length);
                out.write(bytes, 0, bytes.length);
            }
        }

        /** An announcement with a pointer back to the service name, as mDNS libraries write it. */
        static byte[] announce(String instance, String service, int port, long life) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            number(out, 0, 2);
            number(out, 0x8400, 2);
            for (int count : new int[]{0, 1, 0, 2}) number(out, count, 2);
            name(out, service + ".local");
            out.write(0);
            number(out, 12, 2);
            number(out, 1, 2);
            number(out, life, 4);
            number(out, instance.length() + 3, 2);
            int instanceAt = out.size();
            name(out, instance);
            number(out, 0xc000 | 12, 2);
            // The PC may name itself 127.0.0.1
            number(out, 0xc000 | instanceAt, 2);
            number(out, 1, 2);
            number(out, 0x8001, 2);
            number(out, life, 4);
            number(out, 4, 2);
            out.write(new byte[]{127, 0, 0, 1}, 0, 4);
            number(out, 0xc000 | instanceAt, 2);
            number(out, 33, 2);
            number(out, 0x8001, 2);
            number(out, life, 4);
            number(out, 8, 2);
            number(out, 0, 4);
            number(out, port, 2);
            number(out, 0xc000 | instanceAt, 2);
            return out.toByteArray();
        }
    }

    private Fakes() {
    }
}
