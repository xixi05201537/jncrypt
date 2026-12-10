package com.aoizz.jncrypt.sample;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * REST 接口层测试：走完整的 HTTP → Controller → Service → MyBatis → MySQL 链路。
 *
 * <p>如果你想看「前端拿到什么」，这一组最直观。</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("REST 接口：端到端效果")
class ApiTest extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("POST 新增：响应返回明文，库里是密文")
    void postCreatesWithPlaintextResponse() throws Exception {
        String body = "{"
                + "\"name\":\"张三丰\","
                + "\"mobile\":\"13812348000\","
                + "\"idCard\":\"110101199001011234\","
                + "\"email\":\"zhangsanfeng@example.com\","
                + "\"accountNo\":\"API-001\","
                + "\"remark\":\"接口测试备注\","
                + "\"age\":30"
                + "}";

        MvcResult result = mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes("UTF-8")))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode resp = json.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        long id = resp.get("id").asLong();

        assertEquals("张三丰", resp.get("name").asText(), "POST 响应返回的是原始入参（明文）");
        assertEquals("110101199001011234", resp.get("idCard").asText());

        // 库里必须是密文
        assertIsCipher(rawIdCard(id), "接口新增的身份证");
        assertIsCipher(rawRemark(id), "接口新增的备注");
        assertEquals("张三丰", raw(id, "name"), "姓名只脱敏不加密，库里是明文");
    }

    @Test
    @DisplayName("GET 查询：返回脱敏后的数据")
    void getReturnsMaskedData() throws Exception {
        String body = "{\"name\":\"李四光\",\"mobile\":\"13900000001\","
                + "\"idCard\":\"110101199002022345\",\"email\":\"lisi@example.com\","
                + "\"accountNo\":\"API-002\",\"remark\":\"备注\",\"age\":25}";

        MvcResult created = mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes("UTF-8")))
                .andReturn();
        long id = json.readTree(created.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).get("id").asLong();

        MvcResult result = mockMvc.perform(get("/users/" + id))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode resp = json.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));

        assertEquals("李**", resp.get("name").asText(), "姓名应脱敏");
        assertEquals("139****0001", resp.get("mobile").asText(), "手机号应脱敏");
        assertEquals("110***********2345", resp.get("idCard").asText(),
                "身份证应解密后脱敏");
        assertEquals("****@example.com", resp.get("email").asText(),
                "本地部分不超过 4 位时整体遮蔽，域名保留");
        assertEquals("备注", resp.get("remark").asText(),
                "备注只加密不脱敏，返回明文");
        assertEquals(25, resp.get("age").asInt(), "普通字段原样返回");
    }

    @Test
    @DisplayName("GET 按账号查询：确定性加密生效")
    void getByAccountQuery() throws Exception {
        String body = "{\"name\":\"王五\",\"mobile\":\"13700000001\","
                + "\"idCard\":\"110101199003033456\",\"email\":\"wangwu@example.com\","
                + "\"accountNo\":\"API-QUERY-1\",\"age\":40}";

        mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes("UTF-8")))
                .andExpect(status().isOk());

        MvcResult result = mockMvc.perform(get("/users/by-account")
                        .param("accountNo", "API-QUERY-1"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode resp = json.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        assertNotNull(resp.get("id"), "应能按明文账号查到记录");
        assertEquals("API-QUERY-1", resp.get("accountNo").asText());
    }

    @Test
    @DisplayName("GET 列表：所有记录都脱敏")
    void listAllMasked() throws Exception {
        for (int i = 0; i < 3; i++) {
            String body = "{\"name\":\"用户" + i + "\",\"mobile\":\"1380000000" + i + "\","
                    + "\"idCard\":\"11010119900101000" + i + "\",\"email\":\"u" + i + "@example.com\","
                    + "\"accountNo\":\"API-LIST-" + i + "\",\"age\":20}";
            mockMvc.perform(post("/users")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body.getBytes("UTF-8")));
        }

        MvcResult result = mockMvc.perform(get("/users"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode arr = json.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(3, arr.size());

        for (JsonNode item : arr) {
            String idCard = item.get("idCard").asText();
            assertTrue(idCard.contains("*"), "列表每行身份证都应脱敏：" + idCard);
            assertTrue(item.get("mobile").asText().contains("*"), "手机号应脱敏");
            assertTrue(!idCard.matches("\\d{18}"), "不应返回完整身份证");
        }
    }

    @Test
    @DisplayName("完整链路：新增 → 查询 → 更新 → 再查询")
    void fullLifecycle() throws Exception {
        // 1. 新增
        String createBody = "{\"name\":\"赵六\",\"mobile\":\"13600000001\","
                + "\"idCard\":\"110101199004044567\",\"email\":\"zhaoliu@example.com\","
                + "\"accountNo\":\"API-003\",\"remark\":\"初始备注\",\"age\":35}";
        MvcResult created = mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody.getBytes("UTF-8")))
                .andReturn();
        long id = json.readTree(created.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).get("id").asLong();

        // 2. 查询
        JsonNode first = json.readTree(mockMvc.perform(get("/users/" + id))
                .andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("赵*", first.get("name").asText(), "2 字姓名保留姓氏");
        assertEquals("初始备注", first.get("remark").asText());

        // 3. 更新
        String updateBody = "{\"name\":\"赵六\",\"mobile\":\"13600000001\","
                + "\"idCard\":\"110101199905055678\",\"email\":\"zhaoliu@example.com\","
                + "\"accountNo\":\"API-003\",\"remark\":\"更新后的备注\",\"age\":36}";
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/users/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody.getBytes("UTF-8")))
                .andExpect(status().isOk());

        // 4. 再查
        JsonNode second = json.readTree(mockMvc.perform(get("/users/" + id))
                .andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("110***********5678", second.get("idCard").asText(),
                "更新后的身份证应正确加密再解密脱敏");
        assertEquals("更新后的备注", second.get("remark").asText());
        assertEquals(36, second.get("age").asInt());

        // 库里仍是密文
        assertIsCipher(rawIdCard(id), "更新后的身份证");
    }

    @Test
    @DisplayName("删除")
    void deleteUser() throws Exception {
        String body = "{\"name\":\"孙七\",\"mobile\":\"13500000001\","
                + "\"idCard\":\"110101199005055678\",\"email\":\"s@example.com\","
                + "\"accountNo\":\"API-DEL\",\"age\":28}";
        MvcResult created = mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes("UTF-8")))
                .andReturn();
        long id = json.readTree(created.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).get("id").asLong();

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/users/" + id))
                .andExpect(status().isOk());

        assertEquals(0, rowCount(), "记录应已删除");
    }
}
