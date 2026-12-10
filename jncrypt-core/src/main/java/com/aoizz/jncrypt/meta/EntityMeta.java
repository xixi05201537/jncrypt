package com.aoizz.jncrypt.meta;

import java.util.Collections;
import java.util.List;

/**
 * 一个类的字段元数据集合。
 *
 * <p>{@link #fields()} 只包含<b>需要处理或需要继续遍历</b>的字段，
 * 不含普通标量字段——这样遍历代价与规则数量成正比，而不是与字段总数成正比。</p>
 *
 * <p>不可变，线程安全。</p>
 */
public final class EntityMeta {

    private final Class<?> type;
    private final List<FieldMeta> fields;
    private final boolean hasRules;

    EntityMeta(Class<?> type, List<FieldMeta> fields) {
        this.type = type;
        this.fields = Collections.unmodifiableList(fields);
        boolean any = false;
        for (FieldMeta f : fields) {
            if (f.hasAnyRule()) {
                any = true;
                break;
            }
        }
        this.hasRules = any;
    }

    public Class<?> type() {
        return type;
    }

    public List<FieldMeta> fields() {
        return fields;
    }

    /** 是否至少有一个字段带规则。 */
    public boolean hasRules() {
        return hasRules;
    }

    /** 是否没有任何值得遍历的内容（既无规则、也无容器/嵌套字段）。 */
    public boolean isEmpty() {
        return fields.isEmpty();
    }

    @Override
    public String toString() {
        return "EntityMeta{" + type.getSimpleName() + ", fields=" + fields.size()
                + ", hasRules=" + hasRules + "}";
    }
}
