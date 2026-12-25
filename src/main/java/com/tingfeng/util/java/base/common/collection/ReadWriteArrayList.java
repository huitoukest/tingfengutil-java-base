package com.tingfeng.util.java.base.common.collection;

import java.util.*;
import java.util.function.Predicate;

/**
 * 高性能读写列表，采用「写时复制（Copy-On-Write）快照读」实现。
 *
 * <p>内部仅维护一个 {@code volatile Object[] snapshot}：读操作只需一次 volatile
 * 读取即可基于不可变数组完成，完全无锁；写操作在 {@code writeLock} 内复制新数组，
 * 构造完成后一次性替换 {@code snapshot}，从而保证读者永远看到完整、一致的快照。
 *
 * <p>适用于读多写少场景。迭代器 {@link #iterator()} 保持惰性弱一致语义，
 * {@link #listIterator()}、{@link #subList(int, int)} 与 {@link #spliterator()}
 * 基于创建时的快照副本。
 *
 * @param <E> 元素类型
 */
public class ReadWriteArrayList<E> extends AbstractList<E> implements List<E> {

    private static final Object[] EMPTY = new Object[0];

    private final Object writeLock = new Object();
    private volatile Object[] snapshot = EMPTY;

    public ReadWriteArrayList() {
        super();
    }

    public ReadWriteArrayList(Collection<? extends E> c) {
        super();
        snapshot = c.toArray();
    }

    @SuppressWarnings("unchecked")
    private E elementAt(Object[] s, int index) {
        return (E) s[index];
    }

    private static int indexOfIn(Object[] s, Object o) {
        for (int i = 0; i < s.length; i++) {
            if (Objects.equals(o, s[i])) {
                return i;
            }
        }
        return -1;
    }

    private static int lastIndexOfIn(Object[] s, Object o) {
        for (int i = s.length - 1; i >= 0; i--) {
            if (Objects.equals(o, s[i])) {
                return i;
            }
        }
        return -1;
    }

    private static void checkElementIndex(Object[] s, int index) {
        if (index < 0 || index >= s.length) {
            throw new IndexOutOfBoundsException("Index: " + index + ", Size: " + s.length);
        }
    }

    private static void checkPositionIndex(Object[] s, int index) {
        if (index < 0 || index > s.length) {
            throw new IndexOutOfBoundsException("Index: " + index + ", Size: " + s.length);
        }
    }

    @Override
    public E get(int index) {
        Object[] s = snapshot;
        checkElementIndex(s, index);
        return elementAt(s, index);
    }

    @Override
    public int size() {
        return snapshot.length;
    }

    @Override
    public boolean isEmpty() {
        return snapshot.length == 0;
    }

    @Override
    public boolean contains(Object o) {
        return indexOfIn(snapshot, o) >= 0;
    }

    @Override
    public int indexOf(Object o) {
        return indexOfIn(snapshot, o);
    }

    @Override
    public int lastIndexOf(Object o) {
        return lastIndexOfIn(snapshot, o);
    }

    @Override
    public boolean containsAll(Collection<?> c) {
        Object[] s = snapshot;
        for (Object e : c) {
            if (indexOfIn(s, e) < 0) {
                return false;
            }
        }
        return true;
    }

    @Override
    public Object[] toArray() {
        return snapshot.clone();
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T[] toArray(T[] a) {
        Object[] s = snapshot;
        int size = s.length;
        if (a.length < size) {
            return (T[]) Arrays.copyOf(s, size, a.getClass());
        }
        System.arraycopy(s, 0, a, 0, size);
        if (a.length > size) {
            a[size] = null;
        }
        return a;
    }

    @Override
    public Iterator<E> iterator() {
        return new Iterator<E>() {
            private int cursor = 0;
            private int lastReturned = -1;

            @Override
            public boolean hasNext() {
                return cursor < snapshot.length;
            }

            @Override
            public E next() {
                Object[] s = snapshot;
                if (cursor >= s.length) {
                    throw new NoSuchElementException();
                }
                lastReturned = cursor;
                return elementAt(s, cursor++);
            }

            @Override
            public void remove() {
                if (lastReturned < 0) {
                    throw new IllegalStateException();
                }
                synchronized (writeLock) {
                    Object[] s = snapshot;
                    int index = lastReturned;
                    checkElementIndex(s, index);
                    Object[] next = new Object[s.length - 1];
                    System.arraycopy(s, 0, next, 0, index);
                    System.arraycopy(s, index + 1, next, index, s.length - index - 1);
                    snapshot = next;
                    modCount++;
                    cursor = index;
                    lastReturned = -1;
                }
            }
        };
    }

    @Override
    public Spliterator<E> spliterator() {
        return Spliterators.spliteratorUnknownSize(snapshotIterator(snapshot), Spliterator.ORDERED);
    }

    private Iterator<E> snapshotIterator(Object[] s) {
        return new Iterator<E>() {
            private int cursor = 0;

            @Override
            public boolean hasNext() {
                return cursor < s.length;
            }

            @Override
            public E next() {
                if (cursor >= s.length) {
                    throw new NoSuchElementException();
                }
                return elementAt(s, cursor++);
            }
        };
    }

    @Override
    public ListIterator<E> listIterator() {
        return listIterator(0);
    }

    @Override
    public ListIterator<E> listIterator(int index) {
        Object[] s = snapshot;
        checkPositionIndex(s, index);
        // 捕获快照副本；迭代器的增删改写仅作用于副本，不影响原列表
        ArrayList<E> copy = new ArrayList<>(s.length);
        for (int i = 0; i < s.length; i++) {
            copy.add(elementAt(s, i));
        }
        return copy.listIterator(index);
    }

    @Override
    public List<E> subList(int fromIndex, int toIndex) {
        Object[] s = snapshot;
        if (fromIndex < 0 || toIndex > s.length) {
            throw new IndexOutOfBoundsException("fromIndex: " + fromIndex + ", toIndex: " + toIndex
                    + ", Size: " + s.length);
        }
        if (fromIndex > toIndex) {
            throw new IllegalArgumentException("fromIndex: " + fromIndex + " > toIndex: " + toIndex);
        }
        // 返回独立快照副本，对原列表的后续修改不影响 subList
        ArrayList<E> sub = new ArrayList<>(toIndex - fromIndex);
        for (int i = fromIndex; i < toIndex; i++) {
            sub.add(elementAt(s, i));
        }
        return sub;
    }

    @Override
    public boolean add(E e) {
        synchronized (writeLock) {
            Object[] s = snapshot;
            Object[] next = Arrays.copyOf(s, s.length + 1);
            next[s.length] = e;
            snapshot = next;
            modCount++;
            return true;
        }
    }

    @Override
    public void add(int index, E element) {
        synchronized (writeLock) {
            Object[] s = snapshot;
            checkPositionIndex(s, index);
            Object[] next = new Object[s.length + 1];
            System.arraycopy(s, 0, next, 0, index);
            next[index] = element;
            System.arraycopy(s, index, next, index + 1, s.length - index);
            snapshot = next;
            modCount++;
        }
    }

    @Override
    public E set(int index, E element) {
        synchronized (writeLock) {
            Object[] s = snapshot;
            checkElementIndex(s, index);
            E old = elementAt(s, index);
            Object[] next = s.clone();
            next[index] = element;
            snapshot = next;
            return old;
        }
    }

    @Override
    public E remove(int index) {
        synchronized (writeLock) {
            Object[] s = snapshot;
            checkElementIndex(s, index);
            E old = elementAt(s, index);
            Object[] next = new Object[s.length - 1];
            System.arraycopy(s, 0, next, 0, index);
            System.arraycopy(s, index + 1, next, index, s.length - index - 1);
            snapshot = next;
            modCount++;
            return old;
        }
    }

    @Override
    public boolean remove(Object o) {
        synchronized (writeLock) {
            Object[] s = snapshot;
            int index = indexOfIn(s, o);
            if (index < 0) {
                return false;
            }
            Object[] next = new Object[s.length - 1];
            System.arraycopy(s, 0, next, 0, index);
            System.arraycopy(s, index + 1, next, index, s.length - index - 1);
            snapshot = next;
            modCount++;
            return true;
        }
    }

    @Override
    public void clear() {
        synchronized (writeLock) {
            if (snapshot.length > 0) {
                snapshot = EMPTY;
                modCount++;
            }
        }
    }

    @Override
    public boolean addAll(Collection<? extends E> c) {
        Object[] added = c.toArray();
        if (added.length == 0) {
            return false;
        }
        synchronized (writeLock) {
            Object[] s = snapshot;
            Object[] next = Arrays.copyOf(s, s.length + added.length);
            System.arraycopy(added, 0, next, s.length, added.length);
            snapshot = next;
            modCount++;
            return true;
        }
    }

    @Override
    public boolean addAll(int index, Collection<? extends E> c) {
        synchronized (writeLock) {
            Object[] s = snapshot;
            checkPositionIndex(s, index);
            Object[] added = c.toArray();
            if (added.length == 0) {
                return false;
            }
            Object[] next = new Object[s.length + added.length];
            System.arraycopy(s, 0, next, 0, index);
            System.arraycopy(added, 0, next, index, added.length);
            System.arraycopy(s, index, next, index + added.length, s.length - index);
            snapshot = next;
            modCount++;
            return true;
        }
    }

    @Override
    public boolean removeAll(Collection<?> c) {
        Objects.requireNonNull(c);
        synchronized (writeLock) {
            Object[] s = snapshot;
            Object[] tmp = new Object[s.length];
            int w = 0;
            boolean modified = false;
            for (Object e : s) {
                if (c.contains(e)) {
                    modified = true;
                } else {
                    tmp[w++] = e;
                }
            }
            if (!modified) {
                return false;
            }
            snapshot = Arrays.copyOf(tmp, w);
            modCount++;
            return true;
        }
    }

    @Override
    public boolean retainAll(Collection<?> c) {
        Objects.requireNonNull(c);
        synchronized (writeLock) {
            Object[] s = snapshot;
            Object[] tmp = new Object[s.length];
            int w = 0;
            boolean modified = false;
            for (Object e : s) {
                if (c.contains(e)) {
                    tmp[w++] = e;
                } else {
                    modified = true;
                }
            }
            if (!modified) {
                return false;
            }
            snapshot = Arrays.copyOf(tmp, w);
            modCount++;
            return true;
        }
    }

    @Override
    public boolean removeIf(Predicate<? super E> filter) {
        Objects.requireNonNull(filter);
        synchronized (writeLock) {
            Object[] s = snapshot;
            Object[] tmp = new Object[s.length];
            int w = s.length;
            boolean modified = false;
            // 保持与旧实现一致的逆序谓词遍历顺序
            for (int i = s.length - 1; i >= 0; i--) {
                if (filter.test(elementAt(s, i))) {
                    modified = true;
                } else {
                    tmp[--w] = s[i];
                }
            }
            if (!modified) {
                return false;
            }
            snapshot = Arrays.copyOfRange(tmp, w, s.length);
            modCount++;
            return true;
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public void sort(Comparator<? super E> c) {
        synchronized (writeLock) {
            E[] next = (E[]) snapshot.clone();
            Arrays.sort(next, c);
            snapshot = next;
            modCount++;
        }
    }

    @Override
    public int hashCode() {
        int h = 1;
        for (Object e : snapshot) {
            h = 31 * h + (e == null ? 0 : e.hashCode());
        }
        return h;
    }

    @Override
    public boolean equals(Object o) {
        if (o == this) {
            return true;
        }
        if (!(o instanceof List)) {
            return false;
        }
        Object[] s = snapshot;
        Iterator<?> it = ((List<?>) o).iterator();
        for (Object e : s) {
            if (!it.hasNext() || !Objects.equals(e, it.next())) {
                return false;
            }
        }
        return !it.hasNext();
    }
}
