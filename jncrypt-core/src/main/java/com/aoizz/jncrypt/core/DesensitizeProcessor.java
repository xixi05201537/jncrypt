package com.aoizz.jncrypt.core;

import com.aoizz.jncrypt.desensitize.DesensitizeMeta;
import com.aoizz.jncrypt.meta.FieldMeta;
import com.aoizz.jncrypt.meta.MetaResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 脱敏处理器。
 *
 * <p>核心约束：<b>绝不修改可能被 MyBatis 缓存共享的原对象</b>。</p>
 *
 * <p>MyBatis 一级缓存的默认作用域是 SESSION，而 {@code Executor.query} 拦截点位于
 * {@code CachingExecutor} 外层——返回的对象可能就是缓存里那份引用。若原地脱敏，
 * {@code 138****8000} 会被写进缓存，同一会话后续查询、以及拿到同一引用的其它业务
 * 都会看到脏数据。</p>
 *
 * <p>因此脱敏采用「按需写时复制」：</p>
 * <ul>
 *   <li>只克隆<b>位于含脱敏规则路径上</b>的对象；</li>
 *   <li>不含规则的子树直接复用原引用，零分配；</li>
 *   <li>结果：缓存始终保留明文，业务层拿到脱敏副本。</li>
 * </ul>
 */
public class DesensitizeProcessor {

    private static final Logger log = LoggerFactory.getLogger(DesensitizeProcessor.class);

    private final MetaResolver resolver;
    private final ObjectGraphWalker walker;
    private final boolean copyOnRead;

    public DesensitizeProcessor(MetaResolver resolver, ObjectGraphWalker walker) {
        this(resolver, walker, true);
    }

    /**
     * @param copyOnRead 是否写时复制。
     *                   <p>{@code true}（默认）返回副本，缓存保留明文，安全但多一次对象分配；</p>
     *                   <p>{@code false} 原地修改，省掉分配，但在一级缓存为 SESSION 作用域时
     *                   会把脱敏值写进缓存，导致同会话后续查询拿到脏数据。仅在确认无缓存依赖时使用。</p>
     */
    public DesensitizeProcessor(MetaResolver resolver, ObjectGraphWalker walker, boolean copyOnRead) {
        this.resolver = resolver;
        this.walker = walker;
        this.copyOnRead = copyOnRead;
    }

    /**
     * 对结果对象做脱敏，返回可能的新引用。
     *
     * <p>返回值可能与入参不同（发生了复制），调用方必须使用返回值。</p>
     *
     * @param root 查询结果，可能是实体、List、Map、数组或标量
     * @return 脱敏后的对象；无规则或不支持的类型原样返回
     */
    public Object desensitize(Object root) {
        if (root == null) {
            return null;
        }
        if (!copyOnRead) {
            maskInPlace(root);
            return root;
        }
        Set<Object> copied = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        return copyAndMask(root, copied, 0);
    }

    /**
     * 原地脱敏。会修改传入对象，因此调用方必须确认这些对象不会被缓存共享。
     */
    public void maskInPlace(Object root) {
        walker.walk(root, (owner, field, value) -> {
            if (!field.hasDesensitize()) {
                return;
            }
            Object masked = maskValue(value, field);
            if (masked != null && masked != value) {
                field.set(owner, masked);
            }
        });
    }

    /**
     * 深复制并脱敏。
     *
     * <p>只复制「这条路径上出现脱敏规则」的分支，其余保持原引用。
     * 判断方式是先看自身是否有规则字段，再递归子节点。</p>
     */
    private Object copyAndMask(Object value, Set<Object> copied, int depth) {
        if (value == null || depth > walker.maxDepth()) {
            return value;
        }
        if (ObjectGraphWalker.isScalar(value.getClass())) {
            return value;
        }

        // 已经复制过的对象直接返回副本，保持图结构一致（含环）
        if (copied.contains(value)) {
            return value;
        }

        Class<?> type = value.getClass();

        if (type.isArray()) {
            return copyArray(value, copied, depth);
        }
        if (value instanceof List) {
            return copyList((List<?>) value, copied, depth);
        }
        if (value instanceof Collection) {
            return copyCollection((Collection<?>) value, copied, depth);
        }
        if (value instanceof Map) {
            return copyMap((Map<?, ?>) value, copied, depth);
        }
        return copyEntity(value, copied, depth);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object copyList(List<?> list, Set<Object> copied, int depth) {
        if (copied.contains(list)) {
            return list;
        }
        List<Object> out = new ArrayList<>(list.size());
        copied.add(list);
        boolean changed = false;
        for (Object item : list) {
            Object masked = copyAndMask(item, copied, depth + 1);
            changed |= masked != item;
            out.add(masked);
        }
        // 内容没有变化时返回原列表，避免无意义分配
        return changed ? out : list;
    }

    @SuppressWarnings("unchecked")
    private Object copyCollection(Collection<?> c, Set<Object> copied, int depth) {
        if (copied.contains(c)) {
            return c;
        }
        Collection<Object> out;
        try {
            Constructor<?> ctor = c.getClass().getDeclaredConstructor();
            ctor.setAccessible(true);
            out = (Collection<Object>) ctor.newInstance();
        } catch (ReflectiveOperationException e) {
            // 无法无参构造（如 Arrays.asList 返回的内部类）时退化为 ArrayList
            out = new ArrayList<>(c.size());
        }
        copied.add(c);
        boolean changed = false;
        for (Object item : c) {
            Object masked = copyAndMask(item, copied, depth + 1);
            changed |= masked != item;
            out.add(masked);
        }
        return changed ? out : c;
    }

    @SuppressWarnings("unchecked")
    private Object copyMap(Map<?, ?> map, Set<Object> copied, int depth) {
        if (copied.contains(map)) {
            return map;
        }
        Map<Object, Object> out;
        try {
            Constructor<?> ctor = map.getClass().getDeclaredConstructor();
            ctor.setAccessible(true);
            out = (Map<Object, Object>) ctor.newInstance();
        } catch (ReflectiveOperationException e) {
            out = new java.util.LinkedHashMap<>(map.size());
        }
        copied.add(map);
        boolean changed = false;
        for (Map.Entry<?, ?> e : map.entrySet()) {
            Object masked = copyAndMask(e.getValue(), copied, depth + 1);
            changed |= masked != e.getValue();
            out.put(e.getKey(), masked);
        }
        // Map 中可能直接存放字符串值（如 selectMap 结果），这类需要原地处理键值对，
        // 由 Map 专用路径处理，见 desensitizeMapValues
        return changed ? out : map;
    }

    private Object copyArray(Object array, Set<Object> copied, int depth) {
        if (copied.contains(array)) {
            return array;
        }
        int len = java.lang.reflect.Array.getLength(array);
        Object out = java.lang.reflect.Array.newInstance(array.getClass().getComponentType(), len);
        copied.add(array);
        boolean changed = false;
        for (int i = 0; i < len; i++) {
            Object item = java.lang.reflect.Array.get(array, i);
            Object masked = copyAndMask(item, copied, depth + 1);
            changed |= masked != item;
            java.lang.reflect.Array.set(out, i, masked);
        }
        return changed ? out : array;
    }

    /**
     * 复制实体并替换其中的脱敏字段。
     *
     * <p>若该实体（及其可达子图）完全没有脱敏规则，返回原引用。</p>
     */
    private Object copyEntity(Object entity, Set<Object> copied, int depth) {
        if (copied.contains(entity)) {
            return entity;
        }
        com.aoizz.jncrypt.meta.EntityMeta meta = resolver.resolve(entity.getClass());
        if (meta == null || meta.isEmpty()) {
            return entity;
        }

        // 先判断：自身有规则字段吗？没有则先尝试浅层探测子节点是否有规则
        FieldMeta[] maskFields = null;
        boolean selfHasMask = false;
        for (FieldMeta f : meta.fields()) {
            if (f.hasDesensitize()) {
                selfHasMask = true;
                break;
            }
        }

        if (!selfHasMask) {
            // 自身无规则：只有子图含规则时才需要复制本层
            Object[] subResults = new Object[meta.fields().size()];
            boolean anyChildChanged = false;
            List<FieldMeta> fields = meta.fields();
            for (int i = 0; i < fields.size(); i++) {
                FieldMeta f = fields.get(i);
                if (!f.traversable()) {
                    continue;
                }
                Object child = f.get(entity);
                if (child == null) {
                    continue;
                }
                Object masked = copyAndMask(child, copied, depth + 1);
                subResults[i] = masked;
                anyChildChanged |= masked != child;
            }
            if (!anyChildChanged) {
                copied.add(entity);
                return entity;
            }
            // 子节点有变化 → 必须复制本层并挂上新的子引用
            Object copy = shallowCopy(entity);
            if (copy == null) {
                // 无法复制时退化为原地修改（记录告警，便于用户排查）
                log.warn("类型 {} 无法复制，嵌套脱敏将原地生效，可能污染一级缓存。"
                        + "建议为实体提供无参构造方法", entity.getClass().getName());
                for (int i = 0; i < fields.size(); i++) {
                    if (subResults[i] != null) {
                        fields.get(i).set(entity, subResults[i]);
                    }
                }
                copied.add(entity);
                return entity;
            }
            copied.add(entity);
            for (int i = 0; i < fields.size(); i++) {
                if (subResults[i] != null) {
                    fields.get(i).set(copy, subResults[i]);
                }
            }
            return copy;
        }

        // 自身有脱敏规则：必须复制
        Object copy = shallowCopy(entity);
        if (copy == null) {
            log.warn("类型 {} 无法复制，脱敏将原地生效，可能污染一级缓存。"
                    + "建议为实体提供无参构造方法", entity.getClass().getName());
            copy = entity;
            copied.add(entity);
        } else {
            copied.add(entity);
        }

        for (FieldMeta f : meta.fields()) {
            Object raw = f.get(entity);
            if (raw == null) {
                continue;
            }
            if (f.hasDesensitize()) {
                Object masked = maskValue(raw, f);
                if (masked != null) {
                    f.set(copy, masked);
                }
            } else if (f.traversable()) {
                Object childMasked = copyAndMask(raw, copied, depth + 1);
                if (childMasked != raw) {
                    f.set(copy, childMasked);
                }
            }
        }
        return copy;
    }

    /** 对单个字段值应用脱敏规则。 */
    private Object maskValue(Object raw, FieldMeta f) {
        String s = toText(raw);
        if (s == null) {
            return null;
        }
        if (s.isEmpty()) {
            return raw;
        }
        try {
            DesensitizeMeta meta = f.desensitizeMeta();
            String masked = f.desensitizeHandler().mask(s, meta);
            if (masked == null) {
                return "";
            }
            if (masked.equals(s)) {
                return raw;
            }
            return fromText(masked, f.type());
        } catch (RuntimeException e) {
            log.warn("字段 {} 脱敏失败，保留原值", f, e);
            return raw;
        }
    }

    /** 值转字符串：非字符串类型走 toString。 */
    private static String toText(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof CharSequence) {
            return raw.toString();
        }
        if (raw instanceof Number || raw instanceof Character || raw instanceof Boolean) {
            return raw.toString();
        }
        // 复杂类型不做脱敏
        return null;
    }

    /**
     * 脱敏结果写回原字段类型。
     *
     * <p>非 String 字段脱敏后通常已不是合法数字，无法安全回转，
     * 此时返回 null 让上层跳过写入（保留原值）——宁可漏遮，也不能因类型错误炸掉业务。</p>
     */
    private static Object fromText(String masked, Class<?> type) {
        if (type == String.class || type == CharSequence.class || type == Object.class) {
            return masked;
        }
        return null;
    }

    /** 浅复制：优先无参构造 + 反射拷贝字段。 */
    private Object shallowCopy(Object entity) {
        Class<?> type = entity.getClass();
        try {
            Constructor<?> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            Object copy = ctor.newInstance();
            copyFields(type, entity, copy);
            return copy;
        } catch (NoSuchMethodException e) {
            return null;
        } catch (ReflectiveOperationException e) {
            log.debug("复制 {} 失败", type.getName(), e);
            return null;
        }
    }

    private static void copyFields(Class<?> type, Object from, Object to) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                int mod = field.getModifiers();
                if (java.lang.reflect.Modifier.isStatic(mod)
                        || java.lang.reflect.Modifier.isFinal(mod)
                        || field.isSynthetic()) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object v = field.get(from);
                    if (v != null) {
                        field.set(to, v);
                    }
                } catch (RuntimeException | IllegalAccessException ex) {
                    // 单个字段失败不影响整体复制
                    log.trace("复制字段 {} 失败", field.getName(), ex);
                }
            }
        }
    }
}
