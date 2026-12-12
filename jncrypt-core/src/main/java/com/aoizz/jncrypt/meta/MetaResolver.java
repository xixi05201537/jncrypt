package com.aoizz.jncrypt.meta;

import com.aoizz.jncrypt.annotation.Desensitize;
import com.aoizz.jncrypt.annotation.Encrypt;
import com.aoizz.jncrypt.desensitize.DesensitizeMeta;
import com.aoizz.jncrypt.desensitize.rules.BuiltinRules;
import com.aoizz.jncrypt.enums.DesensitizeRule;
import com.aoizz.jncrypt.spi.DesensitizeHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 解析类上的注解，构建并缓存 {@link EntityMeta}。
 *
 * <p>线程安全。缓存无上限增长的风险由「只缓存被业务实际处理的类」这一前提约束——
 * 不缓存 JDK 类与黑名单包下的类。</p>
 */
public class MetaResolver {

    private static final Logger log = LoggerFactory.getLogger(MetaResolver.class);

    /** 永不遍历的包前缀：JDK、框架基础设施。 */
    private static final String[] DEFAULT_IGNORE_PREFIXES = {
            "java.", "javax.", "jakarta.", "sun.", "com.sun.", "jdk.",
            "org.springframework.", "org.apache.ibatis.", "com.baomidou.mybatisplus.core.conditions.",
            "com.baomidou.mybatisplus.core.toolkit.", "org.apache.commons.", "com.google.",
            "net.sf.cglib.", "org.slf4j.", "ch.qos.logback."
    };

    private final Map<Class<?>, EntityMeta> cache = new ConcurrentHashMap<>();
    private final Set<String> ignorePrefixes;
    private final Map<Class<? extends DesensitizeHandler>, DesensitizeHandler> handlerCache =
            new ConcurrentHashMap<>();

    public MetaResolver() {
        this(Collections.emptyList());
    }

    public MetaResolver(Collection<String> extraIgnorePrefixes) {
        Set<String> prefixes = new LinkedHashSet<>();
        Collections.addAll(prefixes, DEFAULT_IGNORE_PREFIXES);
        if (extraIgnorePrefixes != null) {
            for (String p : extraIgnorePrefixes) {
                if (p != null && !p.trim().isEmpty()) {
                    prefixes.add(p.trim());
                }
            }
        }
        this.ignorePrefixes = Collections.unmodifiableSet(prefixes);
    }

    /** 取类的元数据；在包黑名单内或类型不可处理时返回 null。 */
    public EntityMeta resolve(Class<?> type) {
        if (type == null) {
            return null;
        }
        EntityMeta cached = cache.get(type);
        if (cached != null) {
            return cached;
        }
        if (shouldIgnore(type)) {
            return null;
        }
        EntityMeta built = build(type);
        EntityMeta prev = cache.putIfAbsent(type, built);
        return prev != null ? prev : built;
    }

    /** 是否应跳过该类。 */
    public boolean shouldIgnore(Class<?> type) {
        if (type.isPrimitive() || type.isEnum() || type.isArray() || type.isInterface()) {
            return true;
        }
        if (type.isSynthetic() || type.isAnonymousClass() || type.isLocalClass()) {
            return true;
        }
        // 只排除「非静态」内部类：它们需要外部类实例才能构造，
        // 写时复制无法安全实例化。静态嵌套类（含 static class DTO、
        // 枚举内的静态类、测试里的内部实体）是完全正常、可反射构造的，
        // 必须支持——否则用户把实体写成静态内部类时脱敏/加密会静默失效。
        if (type.isMemberClass()
                && !java.lang.reflect.Modifier.isStatic(type.getModifiers())) {
            return true;
        }
        if (type.getClassLoader() == null) {
            // JDK 类由 bootstrap loader 加载
            return true;
        }
        String name = type.getName();
        for (String prefix : ignorePrefixes) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private EntityMeta build(Class<?> type) {
        List<FieldMeta> out = new ArrayList<>();

        // 从当前类向父类遍历：子类字段优先，避免父类同名字段覆盖
        Set<String> seen = new LinkedHashSet<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (seen.contains(field.getName())) {
                    continue;
                }
                seen.add(field.getName());

                int mod = field.getModifiers();
                if (Modifier.isStatic(mod) || Modifier.isFinal(mod) || field.isSynthetic()) {
                    continue;
                }

                FieldMeta fm = resolveField(field);
                if (fm != null) {
                    out.add(fm);
                }
            }
        }
        return new EntityMeta(type, out);
    }

    /**
     * 解析单个字段。
     *
     * @return 无规则且不可遍历的标量字段返回 null（不进入元数据，减少遍历成本）
     */
    private FieldMeta resolveField(Field field) {
        Desensitize d = field.getAnnotation(Desensitize.class);
        Encrypt e = field.getAnnotation(Encrypt.class);

        boolean hasDesensitize = d != null;
        DesensitizeHandler handler = null;
        DesensitizeMeta dMeta = null;

        if (hasDesensitize) {
            dMeta = buildDesensitizeMeta(field, d);
            handler = resolveHandler(d, dMeta.rule());
            if (handler == null) {
                throw new IllegalStateException("无法解析脱敏规则 " + dMeta.rule() + ": " + field);
            }
        }

        String algorithm = null;
        String queryMode = null;
        if (e != null) {
            algorithm = e.algorithm().isEmpty() ? null : e.algorithm();
            queryMode = e.query().name();
            Class<?> ft = field.getType();
            if (ft != String.class && !isConvertibleScalar(ft)) {
                // 类型不支持时给出明确告警，而不是静默跳过
                log.warn("字段 {} 的类型 {} 暂不支持加密，仅 String 与基本类型包装类可用",
                        field, ft.getName());
            }
        }

        boolean traversable = isTraversable(field.getType());
        FieldMeta.ContainerKind kind = kindOf(field.getType());

        if (!hasDesensitize && e == null && !traversable) {
            return null;
        }

        try {
            field.setAccessible(true);
        } catch (RuntimeException ex) {
            log.warn("字段 {} 无法开放访问权限，已跳过", field, ex);
            return null;
        }
        return new FieldMeta(field, hasDesensitize, handler, dMeta,
                e != null, algorithm, queryMode, traversable, kind);
    }

    /** 该类型是否值得继续向下遍历。 */
    private boolean isTraversable(Class<?> type) {
        if (type.isPrimitive() || type.isEnum()) {
            return false;
        }
        if (Collection.class.isAssignableFrom(type)
                || type == Iterable.class
                || Map.class.isAssignableFrom(type)
                || type.isArray()) {
            return true;
        }
        return !shouldIgnore(type);
    }

    private static FieldMeta.ContainerKind kindOf(Class<?> type) {
        if (type.isArray()) {
            return FieldMeta.ContainerKind.ARRAY;
        }
        if (Map.class.isAssignableFrom(type)) {
            return FieldMeta.ContainerKind.MAP;
        }
        if (Collection.class.isAssignableFrom(type) || type == Iterable.class) {
            return FieldMeta.ContainerKind.COLLECTION;
        }
        return FieldMeta.ContainerKind.OBJECT;
    }

    private static boolean isConvertibleScalar(Class<?> t) {
        return t == Long.class || t == Integer.class || t == Short.class || t == Byte.class
                || t == Boolean.class || t == Character.class || t == Double.class
                || t == Float.class || t == java.math.BigDecimal.class
                || t == java.math.BigInteger.class
                || t == java.util.Date.class || t == java.sql.Date.class
                || t == java.sql.Timestamp.class || t == java.time.LocalDate.class
                || t == java.time.LocalDateTime.class || t == java.time.LocalTime.class;
    }

    private DesensitizeMeta buildDesensitizeMeta(Field field, Desensitize d) {
        DesensitizeRule rule = d.rule();
        int prefix = d.prefixKeep();
        int suffix = d.suffixKeep();
        char mask = d.maskChar();

        if (d.handler() == DesensitizeHandler.class) {
            if (prefix >= 0 || suffix >= 0) {
                if (rule == DesensitizeRule.PASSWORD || rule == DesensitizeRule.HIDE) {
                    throw new IllegalArgumentException(field + ": " + rule + " 不能与 prefixKeep 或 suffixKeep 同时使用");
                }
                rule = DesensitizeRule.RETAIN;
            } else if (rule == DesensitizeRule.CUSTOM) {
                rule = DesensitizeRule.HIDE;
            } else if (rule == DesensitizeRule.RETAIN) {
                prefix = 3;
                suffix = 4;
            }
        }
        return new DesensitizeMeta(rule, Math.max(0, prefix), Math.max(0, suffix), mask,
                field.getName(), field.getDeclaringClass().getName());
    }

    private DesensitizeHandler resolveHandler(Desensitize d, DesensitizeRule rule) {
        Class<? extends DesensitizeHandler> hc = d.handler();
        if (hc != DesensitizeHandler.class) {
            return handlerCache.computeIfAbsent(hc, c -> {
                try {
                    return c.getDeclaredConstructor().newInstance();
                } catch (ReflectiveOperationException ex) {
                    throw new IllegalStateException("无法实例化脱敏处理器 " + c.getName()
                            + "，需要无参构造方法", ex);
                }
            });
        }
        return BuiltinRules.get(rule);
    }

    /** 缓存大小，供测试与监控使用。 */
    public int cacheSize() {
        return cache.size();
    }

    /** 清空缓存。仅用于测试或热更新规则后的人工刷新。 */
    public void clear() {
        cache.clear();
    }
}
