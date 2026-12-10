package com.aoizz.jncrypt.sample.extension.controller;

import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.sample.extension.entity.ExtUser;
import com.aoizz.jncrypt.sample.extension.mapper.ExtUserMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 扩展示例接口。
 *
 * <p>用来直观对比「原始值 → 库中密文 → 接口返回」。</p>
 */
@RestController
@RequestMapping("/ext")
public class ExtensionController {

    private final ExtUserMapper mapper;
    private final CryptoEngine cryptoEngine;

    public ExtensionController(ExtUserMapper mapper, CryptoEngine cryptoEngine) {
        this.mapper = mapper;
        this.cryptoEngine = cryptoEngine;
    }

    @PostMapping("/users")
    public ExtUser create(@RequestBody ExtUser user) {
        mapper.insert(user);
        return user;
    }

    @GetMapping("/users/{id}")
    public ExtUser get(@PathVariable Long id) {
        return mapper.selectById(id);
    }

    @GetMapping("/users")
    public List<ExtUser> list() {
        return mapper.selectList(null);
    }

    @GetMapping("/by-account")
    public ExtUser byAccount(@RequestParam String accountNo) {
        return mapper.selectByAccountNo(accountNo);
    }

    /** 查看已注册的算法，验证自定义算法是否生效。 */
    @GetMapping("/algorithms")
    public Map<String, Object> algorithms() {
        Map<String, Object> m = new HashMap<>();
        m.put("default", cryptoEngine.defaultAlgorithm());
        m.put("registered", cryptoEngine.registeredAlgorithms());
        return m;
    }

    /** 加解密失败计数，可接入监控。 */
    @GetMapping("/stats")
    public Map<String, Object> stats() {
        Map<String, Object> m = new HashMap<>();
        m.put("encryptFailures", cryptoEngine.encryptFailures());
        m.put("decryptFailures", cryptoEngine.decryptFailures());
        return m;
    }

    /** 用 TypeHandler 读写 birthday 字段。 */
    @PostMapping("/users/with-birthday")
    public ExtUser createWithBirthday(@RequestBody ExtUser user) {
        mapper.insertWithBirthday(user);
        return mapper.selectBirthday(user.getId());
    }
}
