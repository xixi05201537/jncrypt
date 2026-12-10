package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.sample.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脱敏功能测试。
 *
 * <p>核心命题：<b>数据库是明文，接口看到的是脱敏值</b>。
 * 注意这与加密相反——脱敏只作用于读取路径，不改变存储。</p>
 */
@DisplayName("脱敏：库里明文，接口脱敏")
class DesensitizeTest extends BaseIntegrationTest {

    @Test
    @DisplayName("脱敏字段在库里是明文（脱敏不改变存储）")
    void desensitizeDoesNotChangeStorage() {
        User u = newUser("张三丰", "13812348000", "110101199001011234");
        userMapper.insert(u);

        // 姓名和手机号只加了 @Desensitize，没加 @Encrypt
        String storedMobile = rawMobile(u.getId());
        assertIsPlain(storedMobile, "手机号");
        assertEquals("13812348000", storedMobile, "手机号在库中应是明文");

        String storedName = raw(u.getId(), "name");
        assertEquals("张三丰", storedName, "姓名在库中应是明文");
    }

    @Test
    @DisplayName("查询时按规则脱敏")
    void queryAppliesMaskRules() {
        User u = newUser("张三丰", "13812348000", "110101199001011234");
        userMapper.insert(u);

        User loaded = userMapper.selectById(u.getId());

        assertEquals("张**", loaded.getName(),
                "CHINESE_NAME 保留姓氏，2 个字其余遮蔽");
        assertEquals("138****8000", loaded.getMobile(),
                "MOBILE 保留前 3 后 4");
    }

    @Test
    @DisplayName("加密 + 脱敏组合：先解密再脱敏")
    void encryptThenDesensitize() {
        User u = newUser();
        userMapper.insert(u);

        User loaded = userMapper.selectById(u.getId());

        // idCard 同时有 @Encrypt 和 @Desensitize(ID_CARD)
        assertEquals("110***********1234", loaded.getIdCard(),
                "顺序必须是「先解密得到明文、再按 ID_CARD 脱敏」");

        // 完整明文绝不能出现在返回结果里
        assertNotEquals("110101199001011234", loaded.getIdCard());
        assertFalse(loaded.getIdCard().contains("110101199001011234"));

        // 邮箱同理：解密后按 EMAIL 规则脱敏，保留域名
        assertEquals("zhan********@example.com", loaded.getEmail(),
                "EMAIL 本地部分保留前 4 位，域名完整保留");
    }

    @Test
    @DisplayName("未加注解的字段不受影响")
    void plainFieldsUntouched() {
        User u = newUser();
        u.setAge(30);
        userMapper.insert(u);

        User loaded = userMapper.selectById(u.getId());
        assertEquals(Integer.valueOf(30), loaded.getAge(), "无注解字段应原样返回");
    }

    @Test
    @DisplayName("列表查询每行都脱敏")
    void listQueryMasksEveryRow() {
        userMapper.insert(newUser("张三丰", "13812348000", "110101199001011234"));
        userMapper.insert(newUser("李四光", "13900000001", "110101199002022345"));
        userMapper.insert(newUser("王五", "13700000002", "110101199003033456"));

        List<User> all = userMapper.selectList(null);
        assertEquals(3, all.size());

        for (User x : all) {
            assertTrue(x.getMobile().contains("*"),
                    "每行手机号都应脱敏，实际：" + x.getMobile());
            assertTrue(x.getIdCard().contains("*"),
                    "每行身份证都应脱敏，实际：" + x.getIdCard());
            assertFalse(x.getIdCard().matches("\\d{18}"),
                    "不应返回完整 18 位身份证：" + x.getIdCard());
        }
    }

    @Test
    @DisplayName("单字姓名按「宁可多遮」整体遮蔽")
    void singleCharNameFullyMasked() {
        User u = newUser("李", "13600000001", "110101199004044567");
        userMapper.insert(u);

        User loaded = userMapper.selectById(u.getId());
        assertEquals("*", loaded.getName(),
                "单字姓名无法保留姓氏又遮蔽，规则选择整体遮蔽，不暴露原文");
    }

    @Test
    @DisplayName("非密文条件查询正常（脱敏字段不加密，可 like）")
    void likeQueryOnPlainField() {
        userMapper.insert(newUser("张三丰", "13812348000", "110101199001011234"));

        List<User> found = userMapper.selectByNameLike("张");
        assertEquals(1, found.size(),
                "姓名未加密，like 查询应正常工作");
        assertEquals("张**", found.get(0).getName(),
                "查回来的结果同样经过脱敏");
    }
}
