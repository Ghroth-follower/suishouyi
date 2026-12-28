package app.suishouyi;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Finds VRChat on this network. It announces its OSC port over mDNS. */
final class Discovery {
    static final class Found {
        final String address;
        /** Zero when the answer did not say. */
        final int port;

        Found(String address, int port) {
            this.address = address;
            this.port = port;
        }
    }

    interface Listener {
        void found(Found found);
    }

    /** Ties a socket to the network of the PC. */
    interface Binder {
        void bind(DatagramSocket socket, NetworkInterface on);
    }

    private static final int PORT = 5353;
    private static final String GROUP = "224.0.0.251";
    private static final String OSC = "_osc._udp.local";
    private static final String QUERY = "_oscjson._tcp.local";
    private static final int PTR = 12;
    private static final int SRV = 33;
    private static final int POLL_MS = 40;
    private static final long[] ASK_AT = {0, 300, 1000, 2200};

    /** Asks around for so long. The listener may hear about one PC several times. */
    static void search(List<NetworkInterface> interfaces, long millis, Binder binder, Listener listener)
            throws InterruptedException {
        List<MulticastSocket> sockets = new ArrayList<>();
        try {
            InetAddress group = InetAddress.getByName(GROUP);
            for (NetworkInterface one : interfaces) {
                // Answers come to this port alone, or to everybody on 5353, depending on who answers
                for (int port : new int[]{0, PORT}) {
                    MulticastSocket socket = open(port, one, group, binder);
                    if (socket != null) sockets.add(socket);
                }
            }
            DatagramPacket query = new DatagramPacket(query(), query().length, group, PORT);
            byte[] buffer = new byte[9000];
            long start = System.nanoTime() / 1_000_000;
            int asked = 0;
            for (long passed = 0; passed < millis; passed = System.nanoTime() / 1_000_000 - start) {
                boolean ask = asked < ASK_AT.length && passed >= ASK_AT[asked];
                if (ask) asked++;
                for (MulticastSocket socket : sockets) {
                    if (ask) {
                        try {
                            socket.send(query);
                        } catch (IOException unreachable) {
                            // Another interface may still reach it
                        }
                    }
                    Found found = receive(socket, buffer);
                    if (found != null) listener.found(found);
                }
                if (sockets.isEmpty()) Thread.sleep(POLL_MS);
                if (Thread.interrupted()) throw new InterruptedException();
            }
        } catch (IOException noNetwork) {
            // Nothing to find
        } finally {
            for (MulticastSocket socket : sockets) socket.close();
        }
    }

    /** Interfaces a PC can be behind: Wi-Fi, a hotspot or a cable, not mobile data or a VPN. */
    static List<NetworkInterface> interfaces() {
        List<NetworkInterface> usable = new ArrayList<>();
        try {
            for (NetworkInterface one : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!one.isUp() || one.isLoopback() || one.isPointToPoint() || !one.supportsMulticast()) continue;
                for (InterfaceAddress address : one.getInterfaceAddresses()) {
                    if (address.getAddress() instanceof Inet4Address && address.getAddress().isSiteLocalAddress()) {
                        usable.add(one);
                        break;
                    }
                }
            }
        } catch (SocketException | NullPointerException none) {
            // Some phones have no interfaces at all while offline
        }
        return usable;
    }

    private static MulticastSocket open(int port, NetworkInterface on, InetAddress group, Binder binder) {
        MulticastSocket socket = null;
        try {
            socket = new MulticastSocket(null);
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(port));
            binder.bind(socket, on);
            socket.setNetworkInterface(on);
            socket.setTimeToLive(255);
            socket.setSoTimeout(POLL_MS);
            if (port == PORT) socket.joinGroup(new InetSocketAddress(group, PORT), on);
            return socket;
        } catch (IOException taken) {
            if (socket != null) socket.close();
            return null;
        }
    }

    private static Found receive(MulticastSocket socket, byte[] buffer) {
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        try {
            socket.receive(packet);
        } catch (SocketTimeoutException quiet) {
            return null;
        } catch (IOException broken) {
            return null;
        }
        int port = read(buffer, packet.getLength());
        // VRChat may announce 127.0.0.1, so what counts is where the answer came from
        return port < 0 ? null : new Found(packet.getAddress().getHostAddress(), port);
    }

    static byte[] query() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String[] services = {OSC, QUERY};
        out.write(new byte[]{0, 0, 0, 0, 0, (byte) services.length, 0, 0, 0, 0, 0, 0}, 0, 12);
        for (String service : services) {
            for (String label : service.split("\\.")) {
                out.write(label.length());
                out.write(label.getBytes(StandardCharsets.US_ASCII), 0, label.length());
            }
            out.write(new byte[]{0, 0, PTR, 0, 1}, 0, 5);
        }
        return out.toByteArray();
    }

    /** The OSC port VRChat announces in this packet, 0 when it leaves it out, -1 when it is not VRChat. */
    static int read(byte[] packet, int length) {
        try {
            Reader in = new Reader(packet, length);
            in.at = 2;
            boolean response = (in.number(2) & 0x8000) != 0;
            int questions = in.number(2);
            int records = in.number(2) + in.number(2) + in.number(2);
            if (!response) return -1;
            for (int i = 0; i < questions; i++) {
                in.name();
                in.at += 4;
            }
            int port = -1;
            for (int i = 0; i < records; i++) {
                String name = in.name();
                int type = in.number(2);
                in.at += 2;
                boolean leaving = in.number(4) == 0;
                int end = in.number(2) + in.at;
                if (!leaving && type == PTR && isVrchat(in.name())) port = Math.max(port, 0);
                if (!leaving && type == SRV && isVrchat(name)) {
                    in.at += 4;
                    port = Math.max(port, name.toLowerCase(Locale.ROOT).endsWith(OSC) ? in.number(2) : 0);
                }
                in.at = end;
            }
            return port;
        } catch (ArrayIndexOutOfBoundsException malformed) {
            return -1;
        }
    }

    private static boolean isVrchat(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.contains("vrchat") && (lower.endsWith(OSC) || lower.endsWith(QUERY));
    }

    private static final class Reader {
        final byte[] packet;
        final int length;
        int at;

        Reader(byte[] packet, int length) {
            this.packet = packet;
            this.length = length;
        }

        int number(int bytes) {
            int number = 0;
            for (int i = 0; i < bytes; i++) number = number << 8 | octet(at++);
            return number;
        }

        private int octet(int index) {
            if (index < 0 || index >= length) throw new ArrayIndexOutOfBoundsException();
            return packet[index] & 0xff;
        }

        /** Labels joined by dots. A name may go on earlier in the packet. */
        String name() {
            StringBuilder name = new StringBuilder();
            int from = at;
            int jumps = 0;
            while (true) {
                int size = octet(from++);
                if (size == 0) break;
                if (size >= 0xc0) {
                    int target = (size & 0x3f) << 8 | octet(from++);
                    if (jumps++ == 0) at = from;
                    if (jumps > 20) throw new ArrayIndexOutOfBoundsException();
                    from = target;
                    continue;
                }
                octet(from + size - 1);
                if (name.length() > 0) name.append('.');
                name.append(new String(packet, from, size, StandardCharsets.UTF_8));
                from += size;
            }
            if (jumps == 0) at = from;
            return name.toString();
        }
    }

    private Discovery() {
    }
}
