package com.aoizz.jncrypt.mybatis;

import org.apache.ibatis.cursor.Cursor;

import java.io.IOException;
import java.util.Iterator;
import java.util.function.UnaryOperator;

final class JncryptCursor implements Cursor<Object> {
    private final Cursor<?> delegate;
    private final UnaryOperator<Object> processor;

    private JncryptCursor(Cursor<?> delegate, UnaryOperator<Object> processor) {
        this.delegate = delegate;
        this.processor = processor;
    }

    static Object wrap(Object cursor, UnaryOperator<Object> processor) {
        return new JncryptCursor((Cursor<?>) cursor, processor);
    }

    @Override
    public Iterator<Object> iterator() {
        Iterator<?> rows = delegate.iterator();
        return new Iterator<Object>() {
            @Override
            public boolean hasNext() {
                return rows.hasNext();
            }

            @Override
            public Object next() {
                return processor.apply(rows.next());
            }
        };
    }

    @Override public boolean isOpen() { return delegate.isOpen(); }
    @Override public boolean isConsumed() { return delegate.isConsumed(); }
    @Override public int getCurrentIndex() { return delegate.getCurrentIndex(); }
    @Override public void close() throws IOException { delegate.close(); }
}
