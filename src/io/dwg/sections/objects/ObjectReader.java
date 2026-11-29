package io.dwg.sections.objects;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;

/**
 * 개별 객체 타입의 추가 데이터 파싱 계약.
 */
public interface ObjectReader {
    void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception;
    int objectType();

    /**
     * 타입 코드 다음에 오는 공통 헤더(bitsize, 핸들, EED 등)를 이 리더가 직접 읽는지 여부.
     * false이면 파서가 {@link EntityHeaderReader#readObjectHeader}로 비엔티티 공통 헤더를 먼저 읽고
     * 그 다음 위치에서 {@link #read}를 호출한다.
     */
    default boolean readsOwnHeader() { return true; }

    /**
     * Whether this reader reads the whole data of the object. When it does not (types the
     * specification does not describe), the parser keeps the object's bytes and does not report
     * the unread rest.
     */
    default boolean readsAllData() { return true; }

    /**
     * 핸들 스트림에서 이 타입 고유의 핸들을 읽는다.
     * 파서가 공통 핸들(소유자, 리액터, 확장 사전, 엔티티의 레이어 등)을 읽은 다음 위치에서 호출한다.
     * 상대 핸들은 {@link BitStreamReader#readHandleReference(long)}에 {@code target.handle()}을 넘겨 푼다.
     */
    default void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception { }

    // --- writing (doc/records/design-version-neutral-model.md §3.2): each type writes what it reads ---

    /** Whether {@link #write} and {@link #writeHandles} are written for this type yet. */
    default boolean writes() { return false; }

    /**
     * The counterpart of {@link #read}: writes the same values in the same order, the common
     * header too when {@link #readsOwnHeader()}.
     */
    default void write(DwgObject source, io.dwg.core.io.BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " does not write yet");
    }

    /** The counterpart of {@link #readHandles}. */
    default void writeHandles(DwgObject source, io.dwg.core.io.BitWriter w, DwgVersion v) throws Exception { }

    /**
     * The extended data to write for {@code source} into a {@code v} file: its own, unless the
     * type keeps in it, in some versions, what other versions keep in fields.
     */
    default java.util.List<io.dwg.entities.XDataRecord> extendedData(DwgObject source, DwgVersion v, ObjectWriteContext c) {
        return source.xData();
    }

    /** {@link #writeHandles(DwgObject, io.dwg.core.io.BitWriter, DwgVersion)} for types that need the context. */
    default void writeHandles(DwgObject source, io.dwg.core.io.BitWriter w, DwgVersion v, ObjectWriteContext c) throws Exception {
        writeHandles(source, w, v);
    }
}
