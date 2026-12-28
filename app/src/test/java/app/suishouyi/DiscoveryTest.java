package app.suishouyi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import org.junit.Test;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public class DiscoveryTest {
    private static int read(byte[] packet) {
        return Discovery.read(packet, packet.length);
    }

    @Test
    public void onlyVrchatIsTaken() {
        assertEquals(9000, read(Fakes.Mdns.announce("VRChat-Client-A1B2C3", "_osc._udp", 9000, 120)));
        assertEquals(9010, read(Fakes.Mdns.announce("VRChat-Client-A1B2C3", "_osc._udp", 9010, 120)));
        assertEquals(0, read(Fakes.Mdns.announce("VRChat-Client-A1B2C3", "_oscjson._tcp", 51234, 120)));
        assertEquals(-1, read(Fakes.Mdns.announce("OtherOscApp", "_osc._udp", 9000, 120)));
        assertEquals(-1, read(Fakes.Mdns.announce("VRChat-Client-A1B2C3", "_http._tcp", 80, 120)));
        assertEquals("a goodbye", -1, read(Fakes.Mdns.announce("VRChat-Client-A1B2C3", "_osc._udp", 9000, 0)));
        assertEquals("our own question", -1, read(Discovery.query()));
    }

    @Test
    public void brokenPacketsAreHarmless() {
        byte[] good = Fakes.Mdns.announce("VRChat-Client-A1B2C3", "_osc._udp", 9000, 120);
        Random random = new Random(5);
        for (int i = 0; i < 200_000; i++) {
            byte[] bad = Arrays.copyOf(good, random.nextInt(good.length + 1));
            for (int j = 0; j < 3 && bad.length > 0; j++) bad[random.nextInt(bad.length)] = (byte) random.nextInt();
            read(bad);
        }
    }

    @Test
    public void vrchatIsFoundOnTheNetwork() throws Exception {
        List<NetworkInterface> interfaces = Discovery.interfaces();
        assumeFalse("this machine has no network", interfaces.isEmpty());
        for (boolean direct : new boolean[]{true, false}) {
            try (Fakes.Mdns pc = new Fakes.Mdns(9000, direct)) {
                List<Discovery.Found> found = new ArrayList<>();
                Discovery.search(interfaces, 1200, (socket, on) -> { }, found::add);
                assertFalse("direct " + direct, found.isEmpty());
                assertEquals(9000, found.get(0).port);
                boolean local = false;
                for (NetworkInterface one : interfaces) {
                    for (InetAddress address : Collections.list(one.getInetAddresses())) {
                        local |= address.getHostAddress().equals(found.get(0).address);
                    }
                }
                assertTrue(found.get(0).address, local);
            }
        }
    }

    @Test
    public void searchingWithoutANetworkFindsNothing() throws Exception {
        Discovery.search(new ArrayList<>(), 100, (socket, on) -> { }, found -> {
            throw new AssertionError();
        });
    }
}
