package com.aoizz.jncrypt.core;

import com.aoizz.jncrypt.meta.EntityMeta;
import com.aoizz.jncrypt.meta.FieldMeta;
import com.aoizz.jncrypt.meta.MetaResolver;

import java.lang.reflect.Array;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 对象图遍历器。
 *
 * <p>负责把「任意形状的 MyBatis 参数/结果」展开成可处理的字段集合，
 * 覆盖：单个实体、List/Set、数组、Map（含 {@code @Param} 的 ParamMap）、
 * 多级嵌套、循环引用、MyBatis-Plus 的 {@code ParamMap{et, ew}}。</p>
 *
 * <p>遍历使用 {@link IdentityHashMap} 做环检测，因此双向关联、自引用都不会死循环。</p>
 */
public class ObjectGraphWalker {

    /** 默认最大递归深度。超过后停止下钻，避免超深结构拖垮性能。 */
    public static final int DEFAULT_MAX_DEPTH = 8;

    private final MetaResolver resolver;
    private final int maxDepth;

    public ObjectGraphWalker(MetaResolver resolver) {
        this(resolver, DEFAULT_MAX_DEPTH);
    }

    public ObjectGraphWalker(MetaResolver resolver, int maxDepth) {
        this.resolver = resolver;
        this.maxDepth = maxDepth <= 0 ? DEFAULT_MAX_DEPTH : maxDepth;
    }

    /**
     * 遍历回调。
     *
     * <p>回调在遍历过程中同步执行，允许修改字段值。</p>
     */
    public interface Visitor {
        /**
         * @param owner  字段所属对象
         * @param field  字段元数据
         * @param value  当前值（可能为 null）
         */
        void visit(Object owner, FieldMeta field, Object value);
    }

    /** 遍历根对象图。 */
    public void walk(Object root, Visitor visitor) {
        if (root == null) {
            return;
        }
        Set<Object> visited = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        walkValue(root, visitor, visited, 0);
    }

    /**
     * 遍历任意值：实体、容器或标量。
     */
    private void walkValue(Object value, Visitor visitor, Set<Object> visited, int depth) {
        if (value == null || depth > maxDepth) {
            return;
        }

        // 环检测：同一个对象只处理一次
        if (!visited.add(value)) {
            return;
        }

        Class<?> type = value.getClass();

        // 标量：无需处理
        if (isScalar(type)) {
            return;
        }

        if (type.isArray()) {
            walkArray(value, visitor, visited, depth);
            return;
        }
        if (value instanceof Map) {
            walkMap((Map<?, ?>) value, visitor, visited, depth);
            return;
        }
        if (value instanceof Collection) {
            walkCollection((Collection<?>) value, visitor, visited, depth);
            return;
        }
        if (value instanceof Iterable) {
            walkIterable((Iterable<?>) value, visitor, visited, depth);
            return;
        }

        walkEntity(value, visitor, visited, depth);
    }

    /** 处理普通实体：先处理自身带规则的字段，再下钻可遍历字段。 */
    private void walkEntity(Object entity, Visitor visitor, Set<Object> visited, int depth) {
        EntityMeta meta = resolver.resolve(entity.getClass());
        if (meta == null || meta.isEmpty()) {
            return;
        }

        List<FieldMeta> fields = meta.fields();
        // 先处理规则字段，再下钻：保证同层规则优先执行，避免嵌套对象先被改写
        for (FieldMeta f : fields) {
            if (!f.hasAnyRule()) {
                continue;
            }
            Object current = f.get(entity);
            if (current != null) {
                visitor.visit(entity, f, current);
            }
        }
        for (FieldMeta f : fields) {
            if (!f.traversable()) {
                continue;
            }
            Object child = f.get(entity);
            if (child != null) {
                walkValue(child, visitor, visited, depth + 1);
            }
        }
    }

    private void walkCollection(Collection<?> c, Visitor visitor, Set<Object> visited, int depth) {
        // 快照迭代，容忍回调期间的结构修改
        for (Object item : new java.util.ArrayList<Object>(c)) {
            walkValue(item, visitor, visited, depth + 1);
        }
    }

    private void walkIterable(Iterable<?> it, Visitor visitor, Set<Object> visited, int depth) {
        for (Object item : it) {
            walkValue(item, visitor, visited, depth + 1);
        }
    }

    private void walkArray(Object array, Visitor visitor, Set<Object> visited, int depth) {
        int len = Array.getLength(array);
        for (int i = 0; i < len; i++) {
            Object item = Array.get(array, i);
            walkValue(item, visitor, visited, depth + 1);
        }
    }

    private void walkMap(Map<?, ?> map, Visitor visitor, Set<Object> visited, int depth) {
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            Object v = entry.getValue();
            if (v == null) {
                continue;
            }
            // Key 一般不承载业务实体，只处理 Value；但 MP 的 et/ew 都在 Value 侧，已覆盖
            walkValue(v, visitor, visited, depth + 1);
        }
    }

    /** 是否为无需遍历的标量/不可变类型。 */
    public static boolean isScalar(Class<?> type) {
        return type.isPrimitive()
                || type.isEnum()
                || CharSequence.class.isAssignableFrom(type)
                || Number.class.isAssignableFrom(type)
                || Boolean.class == type
                || Character.class == type
                || type == java.util.Date.class
                || type == java.sql.Date.class
                || type == java.sql.Timestamp.class
                || type == java.sql.Time.class
                || type == java.time.LocalDate.class
                || type == java.time.LocalDateTime.class
                || type == java.time.LocalTime.class
                || type == java.time.Instant.class
                || type == java.time.Year.class
                || type == java.time.YearMonth.class
                || type == java.util.UUID.class
                || type == Class.class
                || type.getName().startsWith("java.time.")
                || type.getName().startsWith("java.util.regex.");
    }

    public int maxDepth() {
        return maxDepth;
    }
}
