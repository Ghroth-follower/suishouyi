package app.suishouyi;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Compares with PuriPuly's own reference values, collected by tools/reference.py. */
public class UpstreamTest {
    private static Object values;

    @BeforeClass
    public static void read() throws Exception {
        try (InputStream in = UpstreamTest.class.getResourceAsStream("/upstream.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[65536];
            for (int read; (read = in.read(buffer)) > 0; ) out.write(buffer, 0, read);
            values = Json.parse(out.toByteArray());
        }
    }

    private static List<Object> all(String name) {
        List<Object> all = Json.array(Json.get(values, name));
        assertTrue(name, all.size() > 0);
        return all;
    }

    private static String text(Object value, String... path) {
        return (String) Json.get(value, path);
    }

    private static Service service(String name) {
        switch (name) {
            case "index": case "index_small": return Service.index();
            case "gemma": return new Service(Service.Kind.OPENROUTER, "test-key", Service.GEMMA, "", null);
            case "deepseek_openrouter": return new Service(Service.Kind.OPENROUTER, "test-key", Service.DEEPSEEK, "", null);
            case "luna_openrouter": return new Service(Service.Kind.OPENROUTER, "test-key", Service.LUNA, "", null);
            case "deepseek": return new Service(Service.Kind.DEEPSEEK, "test-key", Service.DEEPSEEK_MODEL, "", null);
            case "luna": return new Service(Service.Kind.OPENAI, "test-key", "gpt-6-luna", "", null);
            case "qwen": return new Service(Service.Kind.QWEN, "test-key", Service.QWEN_MODEL, Service.QWEN_CHINA, null);
            case "compatible": return new Service(Service.Kind.CUSTOM, "", "", "", Collections.emptyMap());
            default: throw new AssertionError(name);
        }
    }

    @Test
    public void promptsAreTheSame() {
        for (Object one : all("prompts")) {
            assertEquals(text(one, "rendered"),
                    Prompt.system((Boolean) Json.get(one, "luna"), text(one, "source"), text(one, "target")));
        }
    }

    @Test
    public void requestsAreTheSame() throws Exception {
        String typed = text(values, "plain", "text");
        String source = text(values, "plain", "source");
        String target = text(values, "plain", "target");
        for (Object one : all("requests")) {
            String name = text(one, "service");
            List<Object> sent = Json.array(Json.get(one, "sent"));
            Service service;
            if (name.startsWith("compatible")) {
                // What the recording had set up shows only in what it sent
                Map<String, Object> extra = Json.object(Json.parse(text(sent.get(0), "body")));
                String model = (String) extra.remove("model");
                extra.remove("messages");
                extra.remove("stream");
                String url = text(sent.get(0), "url");
                String key = text(sent.get(0), "key");
                service = new Service(Service.Kind.CUSTOM, key == null ? "" : key.substring("Bearer ".length()), model,
                        Service.base(url.substring(0, url.length() - "/chat/completions".length())), extra);
            } else {
                service = service(name);
            }
            Race.Step[] steps = service.plan().routes[0];
            // Requests sent in the same moment were recorded in any order
            Set<List<String>> expected = new HashSet<>();
            for (Object request : sent) expected.add(Arrays.asList(text(request, "url"), text(request, "key"),
                    evenNumbers(text(request, "body"))));
            Set<List<String>> asked = new HashSet<>();
            for (Race.Step step : steps) {
                Service.Outgoing out = service.request(step.endpoint, Prompt.system(service.luna(), source, target),
                        Prompt.user(typed, Collections.emptyList(), target), typed);
                asked.add(Arrays.asList(out.url, out.key.isEmpty() ? null : "Bearer " + out.key,
                        evenNumbers(new String(out.body, StandardCharsets.UTF_8))));
            }
            assertEquals(name, sent.size(), steps.length);
            assertEquals(name, expected, asked);
        }
    }

    /** Python writes 1e-05 where Java writes 1.0E-5. Everything else has to be the same text. */
    private static String evenNumbers(String body) throws Exception {
        String again = Json.write(Json.parse(body));
        return body.contains("1e-05") || body.contains("1.0E-5") ? again : body;
    }

    @Test
    public void contextIsWrittenTheSame() {
        for (Object one : all("messages")) {
            String target = text(one, "target");
            List<Prompt.Earlier> earlier = new ArrayList<>();
            for (Object entry : Json.array(Json.get(one, "context"))) {
                Prompt.Earlier line = new Prompt.Earlier(text(entry, "text"), "", "");
                for (Object translation : Json.array(Json.get(entry, "translations"))) {
                    if (text(translation, "language").equals(target)) {
                        line = new Prompt.Earlier(text(entry, "text"), target, text(translation, "text"));
                    }
                }
                earlier.add(line);
            }
            assertEquals(text(one, "user"), Prompt.user(text(one, "text"), earlier, target));
        }
    }

    @Test
    public void answersAreReadTheSame() {
        for (Object one : all("answers")) {
            String expected = text(one, "text");
            int status = ((Long) Json.get(one, "status")).intValue();
            byte[] body = text(one, "body").getBytes(StandardCharsets.UTF_8);
            String about = Json.write(one);
            try {
                assertEquals(about, expected, Answer.read(service(text(one, "service")).kind, status, body));
            } catch (Failure failure) {
                if (expected != null) fail(about + " " + failure);
                assertEquals(about, status == 200 ? 0 : status, failure.status);
                assertTrue(about + " " + failure, matches(text(one, "category"), failure));
            }
        }
    }

    private static boolean matches(String category, Failure failure) {
        switch (category) {
            case "auth": return failure.why == Failure.Why.KEY || failure.why == Failure.Why.DENIED;
            case "quota": return failure.why == Failure.Why.BALANCE;
            case "rate_limit": return failure.why == Failure.Why.LIMIT;
            case "timeout": return failure.why == Failure.Why.TIMEOUT;
            case "service_unavailable": return failure.why == Failure.Why.SERVER;
            // Everything else PuriPuly does not tell apart, except that some of it says more here
            default: return failure.why != Failure.Why.KEY && failure.why != Failure.Why.DENIED
                    && failure.why != Failure.Why.LIMIT && failure.why != Failure.Why.NETWORK;
        }
    }

    @Test
    public void requestsRaceTheSame() {
        for (Object one : all("races")) {
            String name = text(one, "service");
            Race.Plan plan;
            switch (name) {
                // Steady steps of its own, only recorded for the small model
                case "index_small": plan = new Race.Plan(1, 0, Race.LARGE_THEN_SMALL.routes[0]); break;
                case "gemma": plan = Race.TWO_ROUTES; break;
                case "deepseek_managed": plan = Race.THREE_ROUTES; break;
                case "luna_openrouter": plan = Race.LAST_RESORT; break;
                default: plan = Race.HEDGED;
            }
            Race.Step[] steps = plan.routes[0];
            if (name.equals("index_small")) steps = Arrays.copyOf(steps, 2);
            Long cancelled = (Long) Json.get(one, "cancelled");
            assertEquals(Json.write(one), expected(one),
                    replay(steps, Json.object(Json.get(one, "script")), cancelled == null ? Long.MAX_VALUE : cancelled));
        }
    }

    /** Starts and the outcome. When exactly losers are stopped makes no difference. */
    private static List<String> expected(Object race) {
        List<String> expected = new ArrayList<>();
        for (Object event : Json.array(Json.get(race, "seen"))) {
            List<Object> one = Json.array(event);
            if (!one.get(1).equals("stop")) expected.add(one.get(0) + " " + one.get(1) + " " + one.get(2));
        }
        return expected;
    }

    private static List<String> replay(Race.Step[] steps, Map<String, Object> script, long cancelled) {
        List<String> seen = new ArrayList<>();
        Race race = new Race(steps, 0);
        long[] ends = new long[steps.length];
        Arrays.fill(ends, Long.MAX_VALUE);
        long now = 0;
        while (true) {
            for (int step : race.advance(now)) {
                seen.add(now + " start step " + step);
                Object run = script.get("step " + step);
                ends[step] = now + (run == null ? 1_000_000 : (Long) Json.array(run).get(0));
            }
            if (race.lost()) {
                seen.add(now + " lost null");
                return seen;
            }
            int first = 0;
            for (int i = 1; i < ends.length; i++) if (ends[i] < ends[first]) first = i;
            now = Math.min(Math.min(ends[first], race.nextWake()), cancelled);
            if (now == cancelled) {
                seen.add(now + " cancelled null");
                return seen;
            }
            if (now < ends[first]) continue;
            ends[first] = Long.MAX_VALUE;
            Object result = Json.array(script.get("step " + first)).get(1);
            if (result.equals("answer")) {
                seen.add(now + " won step " + first);
                return seen;
            }
            race.failed(first, result.equals("retryable"));
        }
    }

    @Test
    public void recordingsAreUploadedTheSame() {
        for (Object one : all("uploads")) {
            String about = Json.write(one);
            byte[] wav = null;
            StringBuilder expected = new StringBuilder();
            for (Object part : Json.array(Json.get(one, "parts"))) {
                String file = text(part, "file");
                expected.append("--B\r\nContent-Disposition: form-data; name=\"").append(text(part, "name")).append('"');
                if (file == null) {
                    expected.append("\r\n\r\n").append(text(part, "body"));
                } else {
                    wav = Base64.getDecoder().decode(text(part, "body"));
                    expected.append("; filename=\"").append(file).append("\"\r\nContent-Type: ").append(text(part, "type"))
                            .append("\r\n\r\n").append(new String(wav, StandardCharsets.ISO_8859_1));
                }
                expected.append("\r\n");
            }
            assertNotNull(about, wav);
            byte[] sound = Arrays.copyOfRange(wav, 44, wav.length);
            assertArrayEquals(about, wav, Recording.wav(sound));

            Speech speech = Speech.custom(Service.base(text(one, "endpoint")), "test-key", text(one, "model"));
            Service.Outgoing out = speech.request(Recording.wav(sound), text(one, "source"));
            assertEquals(about, text(one, "url"), out.url);
            assertEquals(about, text(one, "key"), "Bearer " + out.key);
            String boundary = out.type.substring("multipart/form-data; boundary=".length());
            assertEquals(about, expected + "--B--\r\n",
                    new String(out.body, StandardCharsets.ISO_8859_1).replace("--" + boundary, "--B"));
        }
    }

    @Test
    public void pagesBreakTheSame() {
        for (Object one : all("pages")) {
            assertEquals(Json.get(one, "pages"),
                    Texts.pages(text(one, "text"), ((Long) Json.get(one, "width")).intValue()));
        }
    }

    @Test
    public void customServicesAreCheckedTheSame() {
        for (Object one : all("addresses")) {
            List<Object> pair = Json.array(one);
            assertEquals(pair.get(1), Service.base((String) pair.get(0)));
        }
        for (Object one : all("fields")) {
            List<Object> pair = Json.array(one);
            Map<String, Object> extra = Service.extra(Json.write(Json.map((String) pair.get(0), 1)));
            assertEquals(pair.get(1), extra != null);
        }
    }

    @Test
    public void languagesHaveTheSameNames() {
        Map<String, Object> languages = Json.object(Json.get(values, "languages"));
        assertNotNull(languages);
        for (Map.Entry<String, Object> one : languages.entrySet()) {
            assertEquals(one.getValue(), Languages.name(one.getKey()));
        }
        assertEquals(35, Languages.ALL.size());
    }
}
