package io.dwg.entities;

import io.dwg.core.type.CmColor;
import io.dwg.core.type.DwgHandleRef;

/**
 * DwgEntity의 공통 필드 구현.
 * <p>The small codes are kept in bytes (entity mode 0-3, invisibility 0/1, plot style flags 0-3)
 * and the line weight, an 8-bit code in the file, in a float: every drawing has many entities.
 */
public abstract class AbstractDwgEntity extends AbstractDwgObject implements DwgEntity {
    protected byte entityMode;
    protected DwgHandleRef layerHandle;
    protected DwgHandleRef lineTypeHandle;
    protected double lineTypeScale = 1.0;
    protected CmColor color;
    protected byte invisibility;
    protected float lineWeight;
    protected byte plotStyleFlags;
    protected byte lineTypeFlags;
    protected DwgHandleRef plotStyleHandle;
    private byte[] graphicData;
    private Integer transparency;
    private DwgHandleRef colorHandle;

    @Override public boolean isEntity() { return true; }
    @Override public int entityMode() { return entityMode; }
    @Override public DwgHandleRef layerHandle() { return layerHandle; }
    @Override public DwgHandleRef lineTypeHandle() { return lineTypeHandle; }
    @Override public double lineTypeScale() { return lineTypeScale; }
    @Override public CmColor color() { return color; }
    @Override public int invisibility() { return invisibility; }
    @Override public double lineWeight() { return lineWeight; }

    public void setEntityMode(int entityMode) { this.entityMode = (byte) entityMode; }
    public void setLayerHandle(DwgHandleRef layerHandle) { this.layerHandle = layerHandle; }
    public void setLineTypeHandle(DwgHandleRef lineTypeHandle) { this.lineTypeHandle = lineTypeHandle; }
    public void setLineTypeScale(double lineTypeScale) { this.lineTypeScale = lineTypeScale; }
    public void setColor(CmColor color) { this.color = color; }
    public void setInvisibility(int invisibility) { this.invisibility = (byte) invisibility; }
    public void setLineWeight(double lineWeight) { this.lineWeight = (float) lineWeight; }
    public void setPlotStyleFlags(int plotStyleFlags) { this.plotStyleFlags = (byte) plotStyleFlags; }

    /** R2000+: the plot style flags (0 by layer, 1 by block, 2 by dictionary default, 3 by handle). */
    public int plotStyleFlags() { return plotStyleFlags; }

    /**
     * R2000+: how the line type is given (spec §20.4.1): 0 by layer, 1 by block, 2 continuous,
     * 3 by the handle {@link #lineTypeHandle()}. R13/R14 files tell only whether it is by layer;
     * they are read as 0 or 3.
     */
    public int lineTypeFlags() { return lineTypeFlags; }
    public void setLineTypeFlags(int flags) { this.lineTypeFlags = (byte) flags; }

    /** R2000+: the plot style (DXF 390) when {@link #plotStyleFlags()} is 3; otherwise null. */
    public DwgHandleRef plotStyleHandle() { return plotStyleHandle; }
    public void setPlotStyleHandle(DwgHandleRef h) { this.plotStyleHandle = h; }

    /**
     * The proxy graphics stored with the entity (spec §20.4.1 "graphic present", format of
     * chapter 29), as stored; null when there are none.
     */
    public byte[] graphicData() { return graphicData; }
    public void setGraphicData(byte[] data) { this.graphicData = data; }

    /**
     * R2004+: the transparency (spec §2.11, ENC): the type in the high byte (0 by layer, 1 by
     * block, 3 the value in the low byte); null when the entity has none.
     */
    public Integer transparency() { return transparency; }
    public void setTransparency(Integer t) { this.transparency = t; }

    /** R2004+: the AcDbColor (a color book color, spec §2.11 ENC) of the entity, or null. */
    public DwgHandleRef colorHandle() { return colorHandle; }
    public void setColorHandle(DwgHandleRef h) { this.colorHandle = h; }

    /** The R2007+ values of §20.4.1 (material, shadow, visual styles); null while all are defaults. */
    private Appearance appearance;

    /** The R2007+ material, shadow and visual style values of an entity (spec §20.4.1). */
    private static final class Appearance {
        byte materialFlags;
        byte shadowFlags;
        DwgHandleRef material;
        DwgHandleRef shadow;
        DwgHandleRef[] visualStyles = new DwgHandleRef[3];
    }

    private Appearance appearance() {
        if (appearance == null) {
            appearance = new Appearance();
        }
        return appearance;
    }

    /**
     * R2007+: how the material is given (BB, spec §20.4.1): 0 by layer, 1 by block, 2 global,
     * 3 by the handle {@link #materialHandle()}.
     */
    public int materialFlags() { return appearance == null ? 0 : appearance.materialFlags; }
    public void setMaterialFlags(int flags) { if (flags != 0 || appearance != null) appearance().materialFlags = (byte) flags; }

    /** R2007+: the material when {@link #materialFlags()} is 3; otherwise null. */
    public DwgHandleRef materialHandle() { return appearance == null ? null : appearance.material; }
    public void setMaterialHandle(DwgHandleRef h) { if (h != null || appearance != null) appearance().material = h; }

    /** R2007+: the shadow flags (RC, spec §20.4.1). */
    public int shadowFlags() { return appearance == null ? 0 : appearance.shadowFlags & 0xFF; }
    public void setShadowFlags(int flags) { if (flags != 0 || appearance != null) appearance().shadowFlags = (byte) flags; }

    /**
     * R2007+: the handle read after the material's when the shadow flags are 3 (not in the
     * specification: not yet checked against a file); otherwise null.
     */
    public DwgHandleRef shadowHandle() { return appearance == null ? null : appearance.shadow; }
    public void setShadowHandle(DwgHandleRef h) { if (h != null || appearance != null) appearance().shadow = h; }

    /**
     * R2010+: the full (0), face (1) and edge (2) visual style of the entity (spec §20.4.1,
     * "has ... visual style"), or null where it has none.
     */
    public DwgHandleRef visualStyle(int which) { return appearance == null ? null : appearance.visualStyles[which]; }
    public void setVisualStyle(int which, DwgHandleRef h) { if (h != null || appearance != null) appearance().visualStyles[which] = h; }
}
