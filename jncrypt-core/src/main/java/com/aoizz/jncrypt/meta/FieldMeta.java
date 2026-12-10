package com.aoizz.jncrypt.meta;

import com.aoizz.jncrypt.desensitize.DesensitizeMeta;
import com.aoizz.jncrypt.spi.DesensitizeHandler;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * 单个字段的元数据。构建期一次性解析，运行期只做取值/赋值。
 *
 * <p>不可变，线程安全共享。</p>
 */
public final class FieldMeta {

    private final Field field;
    private final String name;
    private final Class<?> type;

    private final boolean hasDesensitize;
    private final DesensitizeHandler desensitizeHandler;
    private final DesensitizeMeta desensitizeMeta;

    private final boolean hasEncrypt;
    private final String algorithm;
    private final String queryMode;

    /** 该字段的值是否需要继续向下遍历（容器、Map、数组或用户自定义类）。 */
    private final boolean traversable;
    /** 容器类型标识，遍历时用于正确展开。 */
    private final ContainerKind containerKind;

    public enum ContainerKind {
        /** 普通对象 */
        OBJECT,
        /** Collection / Iterable */
        COLLECTION,
        /** Map */
        MAP,
        /** 数组 */
        ARRAY
    }

    FieldMeta(Field field, boolean hasDesensitize, DesensitizeHandler desensitizeHandler,
              DesensitizeMeta desensitizeMeta, boolean hasEncrypt,
              String algorithm, String queryMode, boolean traversable,
              ContainerKind containerKind) {
        this.field = field;
        this.name = field.getName();
        this.type = field.getType();
        this.hasDesensitize = hasDesensitize;
        this.desensitizeHandler = desensitizeHandler;
        this.desensitizeMeta = desensitizeMeta;
        this.hasEncrypt = hasEncrypt;
        this.algorithm = algorithm;
        this.queryMode = queryMode;
        this.traversable = traversable;
        this.containerKind = containerKind;
    }

    public String name() {
        return name;
    }

    public Class<?> type() {
        return type;
    }

    public boolean hasDesensitize() {
        return hasDesensitize;
    }

    public boolean hasEncrypt() {
        return hasEncrypt;
    }

    /** 有任意一条规则。 */
    public boolean hasAnyRule() {
        return hasDesensitize || hasEncrypt;
    }

    public DesensitizeHandler desensitizeHandler() {
        return desensitizeHandler;
    }

    public DesensitizeMeta desensitizeMeta() {
        return desensitizeMeta;
    }

    public String algorithm() {
        return algorithm;
    }

    public String queryMode() {
        return queryMode;
    }

    public boolean traversable() {
        return traversable;
    }

    public ContainerKind containerKind() {
        return containerKind;
    }

    /** 读取字段值。访问失败抛出 IllegalStateException，由引擎按失败策略处理。 */
    public Object get(Object target) {
        try {
            return field.get(target);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(
                    "无法读取字段 " + field.getDeclaringClass().getName() + "#" + name, e);
        }
    }

    /** 写入字段值。 */
    public void set(Object target, Object value) {
        try {
            field.set(target, value);
        } catch (IllegalAccessException | IllegalArgumentException e) {
            throw new IllegalStateException(
                    "无法写入字段 " + field.getDeclaringClass().getName() + "#" + name, e);
        }
    }

    /** 该字段是否是 static / final，因而不可写。 */
    public boolean isImmutable() {
        int mod = field.getModifiers();
        return Modifier.isStatic(mod) || Modifier.isFinal(mod);
    }

    @Override
    public String toString() {
        return field.getDeclaringClass().getSimpleName() + "#" + name;
    }
}
