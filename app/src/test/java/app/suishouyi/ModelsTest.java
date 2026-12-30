package app.suishouyi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.res.Resources;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Which models are offered, and how a service's list of them is read. */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "zh-rCN")
public class ModelsTest {
    /** Some of those that SiliconFlow has. */
    static final String[] MIXED = {"Kwai-Kolors/Kolors", "BAAI/bge-m3", "zai-org/GLM-5.3-Flash", "Qwen/Qwen-Image",
            "FunAudioLLM/SenseVoiceSmall", "deepseek-ai/DeepSeek-V4.1-Flash", "BAAI/bge-reranker-v2-m3", "Qwen/Qwen3-ASR-1.7B",
            "tencent/Hunyuan-MT-7B", "PaddlePaddle/PaddleOCR-VL-1.5", "FunAudioLLM/CosyVoice2-0.5B", "Qwen/Qwen3.8-27B"};

    static String list(String... names) {
        List<Object> models = new ArrayList<>();
        for (String name : names) models.add(Json.map("id", name, "object", "model", "created", 1L, "owned_by", ""));
        return Json.write(Json.map("object", "list", "data", models));
    }

    private static Resources texts() {
        return RuntimeEnvironment.getApplication().getResources();
    }

    private static List<String> read(String body, boolean speech) throws Failure {
        return Models.read(200, body.getBytes(StandardCharsets.UTF_8), speech);
    }

    @Test
    public void thoseMadeForTheWorkComeFirst() throws Exception {
        assertEquals(Arrays.asList("deepseek-ai/DeepSeek-V4.1-Flash", "Qwen/Qwen3.8-27B", "tencent/Hunyuan-MT-7B",
                "zai-org/GLM-5.3-Flash", "BAAI/bge-m3", "BAAI/bge-reranker-v2-m3", "FunAudioLLM/CosyVoice2-0.5B",
                "FunAudioLLM/SenseVoiceSmall", "Kwai-Kolors/Kolors", "PaddlePaddle/PaddleOCR-VL-1.5", "Qwen/Qwen-Image",
                "Qwen/Qwen3-ASR-1.7B"), read(list(MIXED), false));
        List<String> speech = read(list(MIXED), true);
        assertEquals(Arrays.asList("FunAudioLLM/SenseVoiceSmall", "Qwen/Qwen3-ASR-1.7B", "BAAI/bge-m3"), speech.subList(0, 3));
        assertEquals("none is left out", MIXED.length, speech.size());
        assertEquals("whisper-large-v3", read(list("llama-3", "whisper-large-v3", "allam"), true).get(0));
    }

    @Test
    public void listsAreReadInAnyForm() throws Exception {
        // The example of DeepSeek's reference
        assertEquals(Arrays.asList("deepseek-flash", "deepseek-v4-pro"), read("{\"object\":\"list\",\"data\":["
                + "{\"id\":\"deepseek-v4-pro\",\"object\":\"model\",\"owned_by\":\"deepseek\"},"
                + "{\"id\":\"deepseek-flash\",\"object\":\"model\",\"owned_by\":\"deepseek\"}]}", false));
        assertEquals(Arrays.asList("a", "B"), read("[{\"id\":\"B\"},{\"id\":\"a\"},{\"id\":\"a\"},{\"id\":3},{\"id\":\"\"},null]", false));
        // Ollama without any model, a page of the web, another service
        for (String none : new String[]{"{\"object\":\"list\",\"data\":null}", "<html></html>", "{}", "\"ok\"", ""}) {
            try {
                fail(read(none, false).toString());
            } catch (Failure failure) {
                assertEquals(Failure.Why.ANSWER, failure.why);
                assertEquals("这个服务没有给出模型列表，可以自己填模型名。", ModelPicker.explain(failure, texts()));
            }
        }
    }

    @Test
    public void refusalsAreExplained() {
        String[][] all = {{"401", "{\"error\":{\"message\":\"Invalid API key\"}}", "密钥不对（401）\nInvalid API key"},
                {"404", "404 page not found", "这个地址没有模型列表。请检查接口地址，或者自己填模型名。"},
                {"500", "", "服务暂时出错（500）"}};
        for (String[] one : all) {
            try {
                Models.read(Integer.parseInt(one[0]), one[1].getBytes(StandardCharsets.UTF_8), true);
                fail(one[0]);
            } catch (Failure failure) {
                assertEquals(one[2], ModelPicker.explain(failure, texts()));
            }
        }
    }

    @Test
    public void listsAreOnlyFetched() {
        Service.Outgoing out = Models.request("https://api.siliconflow.cn/v1", "sk-1");
        assertEquals("https://api.siliconflow.cn/v1/models", out.url);
        assertEquals("sk-1", out.key);
        assertNull(out.body);
        assertFalse(out.nearby);
        assertTrue(Models.request("http://192.168.1.5:11434/v1", "").nearby);
    }

    /** The usual choice is the first one offered, and it is the model that is compared with PuriPuly. */
    @Test
    public void theUsualModelIsOffered() {
        for (Service.Kind kind : new Service.Kind[]{Service.Kind.DEEPSEEK, Service.Kind.QWEN, Service.Kind.OPENROUTER}) {
            assertEquals(Store.defaultModel(kind), Models.known(kind, texts()).keySet().iterator().next());
        }
        for (Service.Kind kind : new Service.Kind[]{Service.Kind.INDEX, Service.Kind.OPENAI, Service.Kind.CUSTOM}) {
            assertEquals(Collections.emptyMap(), Models.known(kind, texts()));
        }
    }
}
