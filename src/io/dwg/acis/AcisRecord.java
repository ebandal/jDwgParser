package io.dwg.acis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One entity record of an ACIS model: its name ("straight-curve", "edge", ...) and its data
 * fields after the fields every entity record starts with (the attribute pointer and, depending
 * on the version, an entity ID and one more pointer; see {@link AcisReader}).
 */
public final class AcisRecord {
    public final String name;
    public final List<AcisToken> data;

    AcisRecord(String name, List<AcisToken> data) {
        this.name = name;
        this.data = Collections.unmodifiableList(data);
    }

    /** The record is of the class or derives from it: "edge" matches "edge" and "tedge-edge". */
    public boolean is(String cls) {
        return name.equals(cls) || name.endsWith("-" + cls);
    }

    /** The pointer fields, in order, up to the first subtype. */
    public List<Integer> pointers() {
        List<Integer> r = new ArrayList<>();
        for (AcisToken t : data) {
            if (t.kind == AcisToken.Kind.OPEN) {
                break;
            }
            if (t.kind == AcisToken.Kind.POINTER) {
                r.add(t.pointer());
            }
        }
        return r;
    }

    /** The numbers, in order, up to the first subtype; a SAB position or vector gives three. */
    public double[] numbers() {
        List<Double> r = new ArrayList<>();
        for (AcisToken t : data) {
            if (t.kind == AcisToken.Kind.OPEN) {
                break;
            }
            if (t.kind == AcisToken.Kind.TRIPLE) {
                for (double v : t.triple()) {
                    r.add(v);
                }
            } else if (t.kind == AcisToken.Kind.INT || t.kind == AcisToken.Kind.DOUBLE) {
                r.add(t.number());
            }
        }
        double[] a = new double[r.size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = r.get(i);
        }
        return a;
    }

    @Override
    public String toString() {
        StringBuilder b = new StringBuilder(name);
        for (AcisToken t : data) {
            b.append(' ').append(t);
        }
        return b.append(" #").toString();
    }
}
