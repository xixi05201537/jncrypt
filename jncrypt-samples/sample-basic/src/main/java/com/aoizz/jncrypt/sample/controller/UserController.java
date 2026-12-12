package com.aoizz.jncrypt.sample.controller;

import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.sample.entity.User;
import com.aoizz.jncrypt.sample.mapper.UserMapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 业务代码：完全不知道加解密与脱敏的存在。
 *
 * <p>你可以用 curl 直接打这些接口看效果，见 README。</p>
 */
@RestController
@RequestMapping("/users")
public class UserController {

    private final UserMapper mapper;
    private final CryptoEngine engine;

    public UserController(UserMapper mapper, CryptoEngine engine) {
        this.mapper = mapper;
        this.engine = engine;
    }

    /**
     * 新增。
     *
     * <p>响应里返回的 user 是<b>同一个对象</b>——不是副本。
     * 它的 id 已被回填，明文也已恢复，可以继续使用。</p>
     */
    @PostMapping
    public User create(@RequestBody User user) {
        mapper.insert(user);
        return user;
    }

    @GetMapping("/{id}")
    public User get(@PathVariable Long id) {
        return mapper.selectById(id);
    }

    @GetMapping
    public List<User> list() {
        return mapper.selectList(null);
    }

    /** 按账号查询（确定性加密，传明文）。 */
    @GetMapping("/by-account")
    public User byAccount(@RequestParam String accountNo) {
        return mapper.selectByAccountCandidates(engine.encryptForEquality(accountNo, null));
    }

    /** 按姓名模糊查询（脱敏字段，未加密，可 like）。 */
    @GetMapping("/search")
    public List<User> search(@RequestParam String name) {
        return mapper.selectByNameLike(name);
    }

    /** 按 Wrapper 查询（验证 MP 条件构造器）。 */
    @GetMapping("/by-mobile")
    public List<User> byMobile(@RequestParam String mobile) {
        return mapper.selectList(new QueryWrapper<User>().eq("mobile", mobile));
    }

    @PutMapping("/{id}")
    public User update(@PathVariable Long id, @RequestBody User user) {
        user.setId(id);
        mapper.updateById(user);
        return mapper.selectById(id);
    }

    @DeleteMapping("/{id}")
    public String delete(@PathVariable Long id) {
        mapper.deleteById(id);
        return "deleted";
    }
}
