package app.suishouyi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class TranslatorTest {
    private final Translator translator = new Translator();

    private String translate(Service service, String text) throws Exception {
        return translator.translate(service, text, "zh-CN", "en", Collections.emptyList());
    }

    private Failure failure(Service service, String text) throws Exception {
        try {
            translate(service, text);
        } catch (Failure failure) {
            return failure;
        }
        fail("translated");
        return null;
    }

    @Test
    public void sendsTheLineWithItsContext() throws Exception {
        try (Fakes.Chat chat = new Fakes.Chat((number, request) -> Fakes.Chat.answer("  Hello!\n"))) {
            String translation = translator.translate(chat.service(), "你好！", "zh-CN", "en",
                    Arrays.asList(new Prompt.Earlier("在吗", "en", "You there?"), new Prompt.Earlier("早", "ja", "おはよう")));
            assertEquals("Hello!", translation);
            assertEquals("<context>\n- [self] \"在吗\" => \"You there?\"\n- [self] \"早\"\n</context>\n\n<input>\n你好！\n</input>",
                    Fakes.Chat.user(chat.requests.get(0)));
            assertTrue(chat.headers.get(0), chat.headers.get(0).contains("User-Agent: " + Http.AGENT));
            assertFalse(chat.headers.get(0), chat.headers.get(0).contains("Authorization"));
        }
    }

    @Test
    public void sendsTheKeyOnlyWhenThereIsOne() throws Exception {
        try (Fakes.Chat chat = new Fakes.Chat((number, request) -> Fakes.Chat.answer("ok"))) {
            Service service = new Service(Service.Kind.CUSTOM, "sk-1", "model", chat.base(), Collections.emptyMap());
            assertEquals("ok", translate(service, "好"));
            assertTrue(chat.headers.get(0).contains("Authorization: Bearer sk-1"));
        }
        Failure failure = failure(new Service(Service.Kind.DEEPSEEK, "密钥", "x", "", null), "好");
        assertEquals(Failure.Why.SETUP, failure.why);
    }

    @Test
    public void tellsWhatWentWrong() throws Exception {
        String[] replies = {"401 {\"error\":{\"message\":\"Invalid API key\"}}", "402 {}", "429 {}", "500 oops", "404 {}",
                "200 {}", "200 not json", "400 {\"error\":{\"code\":\"Arrearage\",\"message\":\"overdue\"}}", "302 {}"};
        Failure.Why[] whys = {Failure.Why.KEY, Failure.Why.BALANCE, Failure.Why.LIMIT, Failure.Why.SERVER, Failure.Why.MISSING,
                Failure.Why.ANSWER, Failure.Why.ANSWER, Failure.Why.BALANCE, Failure.Why.REFUSED};
        try (Fakes.Chat chat = new Fakes.Chat((number, request) -> replies[number])) {
            for (Failure.Why why : whys) assertEquals(why, failure(chat.service(), "好").why);
        }
        assertEquals("密钥不对，请到设置里检查（401）\nInvalid API key",
                new Failure(Failure.Why.KEY, 401, "Invalid API key").fullText());
        // Nobody listens there any more
        Service gone = new Service(Service.Kind.CUSTOM, "", "model", "http://127.0.0.1:1/v1", Collections.emptyMap());
        assertEquals(Failure.Why.NETWORK, failure(gone, "好").why);
        Service unknown = new Service(Service.Kind.CUSTOM, "", "model", "https://no.such.host.invalid/v1", Collections.emptyMap());
        assertEquals(Failure.Why.NETWORK, failure(unknown, "好").why);
    }

    /** Endpoints asked, by the time they were. */
    private static String race(Race.Step[] steps, String failing) {
        StringBuilder seen = new StringBuilder();
        Race race = new Race(steps, 0);
        long now = 0;
        while (now < 10_000) {
            for (int step : race.advance(now)) {
                seen.append(now).append(":").append(steps[step].endpoint).append(" ");
                if (failing.indexOf('0' + steps[step].endpoint) >= 0) race.failed(step, true);
            }
            for (int step : race.advance(now)) seen.append(now).append(":").append(steps[step].endpoint).append(" ");
            now = race.nextWake();
        }
        return seen.toString().trim();
    }

    @Test
    public void freeTranslationPrefersTheLargeModel() {
        Race.Step[][] routes = Race.LARGE_THEN_SMALL.routes;
        assertEquals("0:0 1300:0 4000:1", race(routes[0], ""));
        assertEquals("0:0 0:1 1300:0", race(routes[0], "0"));
        assertEquals("0:1 1300:1 2000:0", race(routes[1], ""));
        assertEquals("0:1 0:0 1300:1", race(routes[1], "1"));
    }

    @Test
    public void aSlowAnswerIsAskedForAgain() throws Exception {
        // The first request hangs, the second answers
        try (Fakes.Chat chat = new Fakes.Chat((number, request) -> {
            if (number == 0) Thread.sleep(6000);
            return Fakes.Chat.answer("answer " + number);
        })) {
            Service service = new Service(Service.Kind.QWEN, "k", "m", chat.base(), null);
            long start = System.nanoTime();
            assertEquals("answer 1", translate(service, "好"));
            long took = (System.nanoTime() - start) / 1_000_000;
            assertTrue("took " + took, took >= 1300 && took < 2300);
        }
    }

    @Test
    public void anErrorIsAskedAgainAtOnce() throws Exception {
        try (Fakes.Chat chat = new Fakes.Chat((number, request) -> number == 0 ? "503 {}" : Fakes.Chat.answer("ok"))) {
            Service service = new Service(Service.Kind.QWEN, "k", "m", chat.base(), null);
            long start = System.nanoTime();
            assertEquals("ok", translate(service, "好"));
            assertTrue((System.nanoTime() - start) / 1_000_000 < 1200);
            assertEquals(2, chat.requests.size());
        }
    }

    @Test
    public void longLinesMayHaveLongTranslations() {
        Service service = new Service(Service.Kind.OPENROUTER, "k", Service.GEMMA, "", null);
        String line = String.join("", Collections.nCopies(80, "长"));
        String body = new String(service.request(0, "s", "u", line).body, java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(body, body.contains("\"max_tokens\":240"));
    }

    @Test
    public void keysOnlyGoUnencryptedToTheLocalNetwork() {
        List<String> near = Arrays.asList("http://127.0.0.1:11434/v1", "http://192.168.1.5:8000", "http://10.0.0.2/v1",
                "http://172.20.1.1", "http://localhost:1234/v1", "http://my-pc:11434", "http://pc.local/v1", "http://[::1]:80");
        List<String> far = Arrays.asList("http://api.example.com/v1", "http://8.8.8.8/v1", "http://172.32.0.1", "http://1921.168.1.1",
                "http://192.168.1.5.example.com", "http://10.evil.com/v1");
        for (String one : near) assertTrue(one, Service.isNearby(one));
        for (String one : far) assertFalse(one, Service.isNearby(one));
    }
}
