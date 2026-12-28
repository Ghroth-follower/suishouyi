package app.suishouyi;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class ChatboxTest {
    /** From PuriPuly's recordings of a long line. */
    private static final String LONG = "Yesterday I went to the new cafe near the station, and the atmosphere was wonderful. The coffee was a little expensive, but the cheesecake was the best I have had this year. They also have a quiet room upstairs with big windows, so next weekend I would like to go there again with everyone, sit by the window, talk about our next trip, and maybe try the strawberry cake as well.";
    private static final List<String> PAGES = Arrays.asList(
            "Yesterday I went to the new cafe near the station, and the atmosphere was wonderful. The coffee was a little expensive, but the cheesecake was",
            "the best I have had this year. They also have a quiet room upstairs with big windows, so next weekend I would like to go there again with",
            "everyone, sit by the window, talk about our next trip, and maybe try the strawberry cake as well.");

    private static Chatbox to(Fakes.Vrchat vrchat) {
        return new Chatbox(packet -> {
            try (DatagramSocket socket = new DatagramSocket()) {
                socket.send(new DatagramPacket(packet, packet.length, InetAddress.getByName("127.0.0.1"), vrchat.port()));
            }
        });
    }

    @Test
    public void packetsAreWhatVrchatReads() {
        assertArrayEquals(new byte[]{'/', 'c', 'h', 'a', 't', 'b', 'o', 'x', '/', 'i', 'n', 'p', 'u', 't', 0, 0,
                ',', 's', 'T', 'F', 0, 0, 0, 0, 'h', 'e', 'y', '!', 0, 0, 0, 0}, Osc.chatbox("hey!"));
        assertArrayEquals(new byte[]{'/', 'c', 'h', 'a', 't', 'b', 'o', 'x', '/', 't', 'y', 'p', 'i', 'n', 'g', 0,
                ',', 'T', 0, 0}, Osc.typing(true));
    }

    @Test
    public void aLongLineComesPageByPage() throws Exception {
        try (Fakes.Vrchat vrchat = new Fakes.Vrchat()) {
            to(vrchat).show(LONG, error -> assertNull(error));
            assertEquals(PAGES, vrchat.chatbox(3, 8000));
            for (int i = 1; i < 3; i++) {
                long gap = vrchat.times.get(i) - vrchat.times.get(i - 1);
                assertTrue("gap " + gap, gap > 2900 && gap < 3400);
            }
        }
    }

    @Test
    public void aNewLineReplacesThePagesNotShownYet() throws Exception {
        try (Fakes.Vrchat vrchat = new Fakes.Vrchat()) {
            Chatbox chatbox = to(vrchat);
            chatbox.show(LONG, error -> { });
            Thread.sleep(3300);
            chatbox.show("Hi, what are you up to today?", error -> { });
            Thread.sleep(3300);
            assertEquals(Arrays.asList(PAGES.get(0), PAGES.get(1), "Hi, what are you up to today?"), vrchat.chatbox());
        }
    }

    @Test
    public void theDotsStopByThemselves() throws Exception {
        try (Fakes.Vrchat vrchat = new Fakes.Vrchat()) {
            Chatbox chatbox = to(vrchat);
            chatbox.composing(true);
            chatbox.composing(true);
            Thread.sleep(500);
            assertEquals(Arrays.asList("/chatbox/typing true"), vrchat.heard);
            chatbox.translating(true);
            chatbox.composing(false);
            chatbox.show("done", error -> { });
            chatbox.translating(false);
            Thread.sleep(300);
            assertEquals(Arrays.asList("/chatbox/typing true", "/chatbox/input done", "/chatbox/typing false"), vrchat.heard);
            chatbox.composing(true);
            Thread.sleep(3300);
            assertEquals("/chatbox/typing false", vrchat.heard.get(4));
            assertEquals(5, vrchat.heard.size());
        }
    }

    @Test
    public void saysWhenNothingWentOut() throws Exception {
        Chatbox chatbox = new Chatbox(packet -> {
            throw new IOException("no network");
        });
        CompletableFuture<IOException> told = new CompletableFuture<>();
        chatbox.show("hey", error -> told.complete(error));
        assertNotNull(told.get(2, TimeUnit.SECONDS));
    }

    @Test
    public void otherScriptsFitThePageToo() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 100; i++) text.append("你好🎀");
        for (String page : Chatbox.split(text.toString())) {
            assertTrue(Texts.length(page) <= Chatbox.WIDTH);
            assertTrue(!Character.isLowSurrogate(page.charAt(0)));
        }
    }
}
