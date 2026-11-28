package io.archlens.domain.model;

/** Enums whose JSON form differs from their Java name (e.g. EXTERNAL_SYSTEM ⇄ "external-system"). */
public interface WireValue {

    String wire();

    static <E extends Enum<E> & WireValue> E fromWire(Class<E> type, String wire) {
        for (E e : type.getEnumConstants()) {
            if (e.wire().equals(wire)) return e;
        }
        throw new IllegalArgumentException("Unknown " + type.getSimpleName() + ": " + wire);
    }
}
