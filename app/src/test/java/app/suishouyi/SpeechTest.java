package app.suishouyi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;

/** What speech services are asked and how their answers are read. */
public class SpeechTest {
    private static final byte[] WAV = Recording.wav(new byte[]{1, 2, 3, 4});

    private static String form(Speech speech, String source) {
        Service.Outgoing out = speech.request(WAV, source);
        String boundary = out.type.substring(out.type.indexOf("boundary=") + 9);
        return new String(out.body, StandardCharsets.ISO_8859_1).replace(boundary, "B")
                .replace(new String(WAV, StandardCharsets.ISO_8859_1), "WAV");
    }

    @Test
    public void openAiGetsItsOwnLanguageField() {
        Speech speech = Speech.known(Speech.Kind.OPENAI, "sk-1", false);
        assertEquals("https://api.openai.com/v1/audio/transcriptions", speech.url);
        assertEquals("--B\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\ngpt-transcribe\r\n"
                + "--B\r\nContent-Disposition: form-data; name=\"languages[]\"\r\n\r\nzh\r\n"
                + "--B\r\nContent-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\nContent-Type: audio/wav\r\n\r\nWAV\r\n"
                + "--B--\r\n", form(speech, "zh-CN"));
        assertFalse(form(speech, Languages.AUTO).contains("language"));
        assertFalse(speech.request(WAV, "en").nearby);
    }

    @Test
    public void theOthersGetWhatTheyKnow() {
        Speech router = Speech.known(Speech.Kind.OPENROUTER, "sk-1", false);
        assertEquals("https://openrouter.ai/api/v1/audio/transcriptions", router.url);
        assertTrue(form(router, "ja").contains("name=\"model\"\r\n\r\nqwen/qwen-audio-3.1-asr-flash\r\n"));
        assertTrue(form(router, "ja").contains("name=\"language\"\r\n\r\nja\r\n"));
        Speech free = Speech.known(Speech.Kind.SILICONFLOW, "sk-1", false);
        assertEquals("https://api.siliconflow.cn/v1/audio/transcriptions", free.url);
        assertTrue(form(free, "zh-CN").contains("name=\"model\"\r\n\r\nFunAudioLLM/SenseVoiceSmall\r\n"));
        assertFalse(form(free, "zh-CN").contains("language"));
    }

    /** Its reference knows no other field, and the answer is the one from there. */
    @Test
    public void deepSeekOnlyGetsTheSound() throws Exception {
        Speech speech = Speech.known(Speech.Kind.DEEPSEEK, "sk-1", false);
        assertEquals("https://api.deepseek.com/v1/tools/asr", speech.url);
        assertEquals("--B\r\nContent-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\nContent-Type: audio/wav\r\n\r\nWAV\r\n"
                + "--B--\r\n", form(speech, "zh-CN"));
        assertEquals("上海今天天气怎么样？", read(Speech.Kind.DEEPSEEK,
                "{\"request_id\":\"...\",\"text\":\"上海今天天气怎么样？\",\"duration_ms\":3200}"));
    }

    /** The example of Alibaba's reference, with the recording in place of an address. */
    @Test
    public void qwenIsAskedAsDocumented() throws Exception {
        Service.Outgoing out = Speech.known(Speech.Kind.QWEN, "sk-1", false).request(WAV, "zh-TW");
        assertEquals("https://dashscope.aliyuncs.com/api/v1/services/aigc/multimodal-generation/generation", out.url);
        assertEquals("application/json", out.type);
        Object content = Json.map("type", "input_audio", "input_audio",
                Json.map("data", "data:audio/wav;base64," + Base64.getEncoder().encodeToString(WAV)));
        Object expected = Json.map("model", "qwen-audio-3.1-asr-flash",
                "input", Json.map("messages", Collections.singletonList(
                        Json.map("role", "user", "content", Collections.singletonList(content)))),
                "parameters", Json.map("format", "wav", "sample_rate", "16000",
                        "language_hints", Collections.singletonList("zh")));
        assertEquals(expected, Json.parse(out.body));
        Speech world = Speech.known(Speech.Kind.QWEN, "sk-1", true);
        assertTrue(world.url.startsWith("https://dashscope-intl.aliyuncs.com/api/v1/"));
        for (String unhinted : new String[]{Languages.AUTO, "uk"}) {
            assertEquals(Json.map("format", "wav", "sample_rate", "16000"),
                    Json.get(Json.parse(world.request(WAV, unhinted).body), "parameters"));
        }
    }

    @Test
    public void customAddressesEndInTheRightPath() {
        assertEquals("https://open.bigmodel.cn/api/paas/v4/audio/transcriptions",
                Speech.custom("https://open.bigmodel.cn/api/paas/v4", "", "m").url);
        assertEquals("https://api.groq.com/openai/v1",
                Store.customBase("api.groq.com/openai/v1/audio/transcriptions", Speech.PATH));
        assertTrue(Speech.custom("http://192.168.1.5:9000", "", "").request(WAV, "en").nearby);
        assertFalse(Speech.custom("https://api.groq.com/openai/v1", "", "").request(WAV, "en").nearby);
        assertFalse("no model, no field", form(Speech.custom("http://192.168.1.5:9000", "", ""), "en").contains("model"));
    }

    private static String read(Speech.Kind kind, String body) throws Failure {
        Speech speech = kind == Speech.Kind.CUSTOM ? Speech.custom("http://pc", "", "") : Speech.known(kind, "k", false);
        return speech.read(200, body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void answersAreUnderstood() throws Exception {
        assertEquals("你好。", read(Speech.Kind.OPENAI, "{\"text\":\" 你好。\\n\",\"languages\":[{\"code\":\"zh\"}]}"));
        assertEquals("hi", read(Speech.Kind.CUSTOM, "{\"transcript\":\"hi\"}"));
        assertEquals("hi", read(Speech.Kind.CUSTOM, "{\"transcription\":{\"text\":\"hi\"}}"));
        assertEquals("", read(Speech.Kind.CUSTOM, "{\"text\":\"\"}"));
        assertEquals("请把报告发给我。", read(Speech.Kind.QWEN, "{\"output\":{\"sentence\":{\"text\":\"发给我。\"},"
                + "\"text\":\"请把报告发给我。\"},\"usage\":{\"duration\":6},\"request_id\":\"1\"}"));
        assertEquals("", read(Speech.Kind.QWEN, "{\"output\":{},\"request_id\":\"1\"}"));
        for (String useless : new String[]{"not json", "{}", "{\"text\":null}", "[]"}) {
            for (Speech.Kind kind : new Speech.Kind[]{Speech.Kind.OPENAI, Speech.Kind.QWEN}) {
                try {
                    fail(read(kind, useless));
                } catch (Failure failure) {
                    assertEquals(Failure.Why.ANSWER, failure.why);
                }
            }
        }
    }

    @Test
    public void refusalsAreUnderstood() {
        String[] bodies = {"{\"code\":\"InvalidApiKey\",\"message\":\"Invalid API-key provided.\",\"request_id\":\"1\"}",
                "{\"code\":30014,\"data\":null,\"message\":\"Token is invalid.\"}",
                "{\"error\":{\"message\":\"User not found.\",\"code\":401}}"};
        for (String body : bodies) {
            try {
                fail(Speech.known(Speech.Kind.QWEN, "k", false).read(401, body.getBytes(StandardCharsets.UTF_8)));
            } catch (Failure failure) {
                assertEquals(Failure.Why.KEY, failure.why);
                assertTrue(failure.detail, body.contains(failure.detail) && failure.detail.length() > 5);
            }
        }
    }

    @Test
    public void onlyWordsAreKept() {
        assertEquals("欢迎大家来体验。", Speech.clean("🎼欢迎大家来体验。😊"));
        assertEquals("好的", Speech.clean("<|zh|><|HAPPY|><|Speech|><|withitn|>好的"));
        assertEquals("nothing but a mark for silence", "", Speech.clean("❓"));
        // Rare characters, joined letters, degrees and prices are no decoration
        for (String kept : new String[]{"𨋢坏了", "क्‍ष", "今天 30℃，5°", "50% ¥20 → 好"}) assertEquals(kept, Speech.clean(kept));
    }

    @Test
    public void spokenWordsFitBetweenTypedOnes() {
        String[][] all = {{"", "你好", "", "你好"}, {"我觉得", "很好看", "。", "很好看"}, {"I think", "it is nice", "", " it is nice"},
                {"I think ", "so", "too", "so "}, {"用", "VRChat", "玩", "VRChat"}, {"안녕", "하세요", "", " 하세요"},
                {"(", "yes", ")", " yes"}, {"Well", ", yes", "!", ", yes"}, {"สวัสดี", "ครับ", "", "ครับ"}};
        for (String[] one : all) assertEquals(Arrays.toString(one), one[3], Texts.between(one[0], one[1], one[2]));
    }

    @Test
    public void theBarFollowsTheLoudness() {
        assertEquals(0, Recording.level(0));
        int before = 0;
        for (int loudness : new int[]{60, 250, 1000, 2500, 5000}) {
            int level = Recording.level(loudness);
            assertTrue(loudness + " " + level, level > before && level <= Voice.LOUDEST);
            before = level;
        }
        assertEquals(Voice.LOUDEST, Recording.level(20_000));
    }
}
