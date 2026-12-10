package com.aoizz.jncrypt.sample.extension.handler;

import com.aoizz.jncrypt.tk.AbstractCryptTypeHandler;

import java.util.Date;

/**
 * 【示例 4】自定义类型处理器 —— Date 字段加解密。
 *
 * <p>继承 {@link AbstractCryptTypeHandler}，只需实现两个转换方法：</p>
 * <ul>
 *   <li>{@code toStringValue} —— Java 值转字符串，交给引擎加密；</li>
 *   <li>{@code fromString} —— 解密后的字符串转回 Java 值。</li>
 * </ul>
 *
 * <p>用法（Mapper 上声明）：</p>
 * <pre>{@code
 * @Result(column = "birthday", property = "birthday",
 *         typeHandler = EncryptDateTypeHandler.class)
 * }</pre>
 *
 * <h3>为什么用时间戳而不是日期字符串</h3>
 * <p>{@code Date.toString()} 依赖时区与 Locale，不同机器可能产生不同结果，
 * 导致跨节点解密后得到不一致的值。用 {@code getTime()}（毫秒时间戳）是确定性的。</p>
 *
 * <h3>与注解方案的区别</h3>
 * <table border="1">
 *   <tr><th></th><th>注解 @Encrypt</th><th>TypeHandler</th></tr>
 *   <tr><td>是否需要改实体</td><td>需要</td><td>不需要</td></tr>
 *   <tr><td>作用范围</td><td>整个应用</td><td>声明它的 statement</td></tr>
 *   <tr><td>支持类型</td><td>String / 基本类型包装类</td><td>任意（自己实现转换）</td></tr>
 *   <tr><td>对 where 条件</td><td>自动处理</td><td>也会生效（注意 like 场景）</td></tr>
 * </table>
 *
 * <p><b>不要对同一字段同时使用注解与 TypeHandler</b>，会重复加解密。</p>
 */
public class EncryptDateTypeHandler extends AbstractCryptTypeHandler<Date> {

    public EncryptDateTypeHandler() {
        super(Date.class);
    }

    @Override
    protected String toStringValue(Date value) {
        // 用毫秒时间戳，避免时区/Locale 差异导致跨节点不一致
        return String.valueOf(value.getTime());
    }

    @Override
    protected Date fromString(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            return new Date(Long.parseLong(text));
        } catch (NumberFormatException e) {
            // 历史明文数据可能是日期字符串而非时间戳，尝试宽松解析
            try {
                return new Date(Long.parseLong(text.replaceAll("[^0-9]", "")));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
    }
}
