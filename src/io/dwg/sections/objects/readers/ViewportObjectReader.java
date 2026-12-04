package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgViewport;
import io.dwg.sections.objects.EntityHeaderReader;
import io.dwg.sections.objects.ObjectReader;

/**
 * VIEWPORT entity (type 34), spec §20.4.38: center 3BD, width BD, height BD, then for R2000+ the
 * fields of the specification's table, kept in the entity's values:
 * <pre>
 *   TARGET, VIEWDIR 3BD, TWIST, VIEWHEIGHT, LENS, FRONTCLIP, BACKCLIP, SNAPANGLE BD,
 *   VIEWCENTER, SNAPBASE, SNAPSPACING, GRIDSPACING 2RD, CIRCLEZOOM BS, R2007+ GRIDMAJOR BS,
 *   FROZENLAYERCOUNT BL, STATUS BL, STYLESHEET TV, RENDERMODE RC, UCSATORIGIN, UCSPERVIEWPORT B,
 *   UCSORIGIN, UCSXDIR, UCSYDIR 3BD, UCSELEVATION BD, UCSORTHOTYPE BS, R2004+ SHADEPLOTMODE BS,
 *   R2007+ DEFAULTLIGHTS B, LIGHTINGTYPE RC, BRIGHTNESS, CONTRAST BD, AMBIENTCOLOR CMC
 *   handles: R13–R14 VPENTHEADER; R2000+ the frozen layers, CLIPBOUNDARY, R2000 VPENTHEADER,
 *            R2000+ NAMEDUCS, BASEUCS, R2007+ BACKGROUND, VISUALSTYLE, SHADEPLOT, SUN
 * </pre>
 */
public class ViewportObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.VIEWPORT.typeCode(); }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        EntityHeaderReader.readEntityHeader(r, v);
        EntityHeaderReader.readCommonEntityData(r, v);
        DwgViewport vp = (DwgViewport) target;

        double[] c = r.read3BitDouble();
        vp.setCenter(Point3D.of(c[0], c[1], c[2]));
        vp.setWidth(r.readBitDouble());
        vp.setHeight(r.readBitDouble());
        fields(vp, Fields.reading(r, v, target.handle()));
        if (vp.value("VIEWHEIGHT") instanceof Double) {
            vp.setViewHeight((Double) vp.value("VIEWHEIGHT"));
        }
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgViewport vp = (DwgViewport) target;
        long self = target.handle();
        if (v.from(DwgVersion.R2000)) {
            int frozen = vp.value("FROZENLAYERCOUNT") instanceof Integer ? (Integer) vp.value("FROZENLAYERCOUNT") : 0;
            for (int i = 0; i < frozen; i++) {
                vp.addFrozenLayerHandle(r.readRef(self));
            }
        }
        handles(vp, Fields.reading(r, v, self));
    }

    @Override
    public boolean writes() { return getClass() == ViewportObjectReader.class; }

    /** FROZENLAYERCOUNT is written as the number of frozen layer handles. */
    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        EntityHeaderReader.writeEntityStart(source, w, v, c);
        DwgViewport vp = (DwgViewport) source;
        Point3D center = vp.center() == null ? Point3D.of(0, 0, 0) : vp.center();
        w.write3BitDouble(center);
        w.writeBitDouble(vp.width());
        w.writeBitDouble(vp.height());
        if (v.from(DwgVersion.R2000)) {
            vp.setValue("FROZENLAYERCOUNT", vp.frozenLayerHandles().size());
        }
        fields(vp, Fields.writing(w, v, source.handle()));
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        DwgViewport vp = (DwgViewport) source;
        if (v.from(DwgVersion.R2000)) {
            // hard pointers until R2000, soft pointers from R2004 (§20.4.38)
            for (io.dwg.core.type.DwgHandleRef h : vp.frozenLayerHandles()) {
                w.writeHandleReference(v.from(DwgVersion.R2004) ? 4 : 5, h.rawHandle(), source.handle());
            }
        }
        handles(vp, Fields.writing(w, v, source.handle()));
    }

    /** The data after the center, width and height, both ways. */
    private static void fields(DwgViewport vp, Fields.Io io) {
        DwgVersion v = io.v;
        if (!v.from(DwgVersion.R2000)) {
            return;
        }
        io.fields(vp, "TARGET 3BD", "VIEWDIR 3BD", "TWIST BD", "VIEWHEIGHT BD", "LENS BD",
                "FRONTCLIP BD", "BACKCLIP BD", "SNAPANGLE BD", "VIEWCENTER 2RD", "SNAPBASE 2RD",
                "SNAPSPACING 2RD", "GRIDSPACING 2RD", "CIRCLEZOOM BS");
        if (v.from(DwgVersion.R2007)) {
            io.fields(vp, "GRIDMAJOR BS");
        }
        io.fields(vp, "FROZENLAYERCOUNT BL", "STATUS BL", "STYLESHEET TV", "RENDERMODE RC",
                "UCSATORIGIN B", "UCSPERVIEWPORT B", "UCSORIGIN 3BD", "UCSXDIR 3BD", "UCSYDIR 3BD",
                "UCSELEVATION BD", "UCSORTHOTYPE BS");
        if (v.from(DwgVersion.R2004)) {
            io.fields(vp, "SHADEPLOTMODE BS");
        }
        if (v.from(DwgVersion.R2007)) {
            io.fields(vp, "DEFAULTLIGHTS B", "LIGHTINGTYPE RC", "BRIGHTNESS BD", "CONTRAST BD",
                    "AMBIENTCOLOR CMC");
        }
    }

    /** The handles after the frozen layers, both ways (codes when nothing was recorded: not yet checked against a file). */
    private static void handles(DwgViewport vp, Fields.Io io) {
        DwgVersion v = io.v;
        if (!v.from(DwgVersion.R2000)) {
            io.handles(vp, 5, "VPENTHEADER");
            return;
        }
        // a soft pointer in §20.4.38; AutoCAD codes it as a hard pointer, null (R2004 material, R2013
        // gh109_1, R2018 Dynblocks) or not (R2013 gh44-error): the samples settled it
        io.handles(vp, 5, "CLIPBOUNDARY");
        if (!v.from(DwgVersion.R2004)) {
            io.handles(vp, 5, "VPENTHEADER");
        }
        io.handles(vp, 5, "NAMEDUCS", "BASEUCS");
        if (v.from(DwgVersion.R2007)) {
            // soft pointer, hard pointer, soft pointer, hard owner (§20.4.38)
            io.handles(vp, 4, "BACKGROUND");
            io.handles(vp, 5, "VISUALSTYLE");
            io.handles(vp, 4, "SHADEPLOT");
            io.handles(vp, 3, "SUN");
        }
    }
}
