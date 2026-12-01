package io.dwg.sections.objects.readers;

import io.dwg.sections.objects.ObjectWriteContext;
import io.dwg.core.io.BitWriter;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;
import io.dwg.entities.concrete.DwgLayout;
import io.dwg.sections.objects.ObjectReader;

/**
 * LAYOUT (a class), spec §20.4.84: the plot settings, then the layout fields, in the order and
 * with the types of the specification's table, kept in the object's values.
 * <pre>
 *   PAGESETUP TV, PRINTER TV, PLOTFLAGS BS, LEFTMARGIN, BOTTOMMARGIN, RIGHTMARGIN, TOPMARGIN,
 *   PAPERWIDTH, PAPERHEIGHT BD, PAPERSIZE TV, PLOTORIGIN 2BD, PAPERUNITS, PLOTROTATION, PLOTTYPE BS,
 *   WINDOWMIN, WINDOWMAX 2BD, R13–R2000 PLOTVIEWNAME T, REALWORLDUNITS, DRAWINGUNITS BD,
 *   STYLESHEET TV, SCALETYPE BS, SCALEFACTOR BD, PAPERIMAGEORIGIN 2BD,
 *   R2004+ SHADEPLOTMODE, SHADEPLOTRESLEVEL, SHADEPLOTDPI BS,
 *   LAYOUTNAME TV, TABORDER BL, LAYOUTFLAGS BS, UCSORIGIN 3BD, LIMMIN, LIMMAX 2RD, INSBASE 3BD,
 *   UCSXDIR, UCSYDIR 3BD, ELEVATION BD, ORTHOTYPE BS, EXTMIN, EXTMAX 3BD, R2004+ VIEWPORTCOUNT BL
 *   handles: (parent, reactors, xdictionary,) R2004+ PLOTVIEW, R2007+ VISUALSTYLE, BLOCK,
 *   LASTVIEWPORT, BASEUCS, NAMEDUCS, R2004+ one per viewport
 * </pre>
 * The specification gives the viewport count as RL; it is a BL. Read as RL, every R2004+ LAYOUT
 * of the samples runs about 32 bits past its data; read as BL, all 340 end their data and their
 * handles exactly.
 */
public class LayoutObjectReader implements ObjectReader {

    @Override
    public int objectType() { return DwgObjectType.LAYOUT.typeCode(); }

    @Override
    public boolean readsOwnHeader() { return false; }

    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        fields((DwgLayout) target, Fields.reading(r, v, target.handle()));
    }

    @Override
    public void readHandles(DwgObject target, BitStreamReader r, DwgVersion v) throws Exception {
        DwgLayout layout = (DwgLayout) target;
        handles(layout, Fields.reading(r, v, target.handle()));
        if (v.from(DwgVersion.R2004) && layout.value("VIEWPORTCOUNT") instanceof Integer) {
            int count = (Integer) layout.value("VIEWPORTCOUNT");
            for (int i = 0; i < count; i++) {
                layout.addViewportHandle(r.readRef(target.handle()));
            }
        }
    }

    @Override
    public boolean writes() { return getClass() == LayoutObjectReader.class; }

    /** VIEWPORTCOUNT (R2004+) is written as the number of viewport handles. */
    @Override
    public void write(DwgObject source, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        DwgLayout layout = (DwgLayout) source;
        if (v.from(DwgVersion.R2004)) {
            layout.setValue("VIEWPORTCOUNT", layout.viewportHandles().size());
        }
        fields(layout, Fields.writing(w, v, source.handle()));
    }

    @Override
    public void writeHandles(DwgObject source, BitWriter w, DwgVersion v) {
        DwgLayout layout = (DwgLayout) source;
        handles(layout, Fields.writing(w, v, source.handle()));
        if (v.from(DwgVersion.R2004)) {
            for (io.dwg.core.type.DwgHandleRef h : layout.viewportHandles()) {
                w.writeHandleReference(4, h.rawHandle(), source.handle());
            }
        }
    }

    /** The data, both ways. */
    private static void fields(DwgLayout layout, Fields.Io io) {
        DwgVersion v = io.v;
        io.fields(layout, "PAGESETUP TV", "PRINTER TV", "PLOTFLAGS BS", "LEFTMARGIN BD",
                "BOTTOMMARGIN BD", "RIGHTMARGIN BD", "TOPMARGIN BD", "PAPERWIDTH BD", "PAPERHEIGHT BD",
                "PAPERSIZE TV", "PLOTORIGIN 2BD", "PAPERUNITS BS", "PLOTROTATION BS", "PLOTTYPE BS",
                "WINDOWMIN 2BD", "WINDOWMAX 2BD");
        if (!v.from(DwgVersion.R2004)) {
            io.fields(layout, "PLOTVIEWNAME TV");
        }
        io.fields(layout, "REALWORLDUNITS BD", "DRAWINGUNITS BD", "STYLESHEET TV", "SCALETYPE BS",
                "SCALEFACTOR BD", "PAPERIMAGEORIGIN 2BD");
        if (v.from(DwgVersion.R2004)) {
            io.fields(layout, "SHADEPLOTMODE BS", "SHADEPLOTRESLEVEL BS", "SHADEPLOTDPI BS");
        }
        io.fields(layout, "LAYOUTNAME TV", "TABORDER BL", "LAYOUTFLAGS BS", "UCSORIGIN 3BD",
                "LIMMIN 2RD", "LIMMAX 2RD", "INSBASE 3BD", "UCSXDIR 3BD", "UCSYDIR 3BD", "ELEVATION BD",
                "ORTHOTYPE BS", "EXTMIN 3BD", "EXTMAX 3BD");
        if (v.from(DwgVersion.R2004)) {
            io.fields(layout, "VIEWPORTCOUNT BL");
        }
    }

    /** The handles before the viewports, both ways; codes without a record those of the specification (§20.4.85), as the R2010+ samples have them. */
    private static void handles(DwgLayout layout, Fields.Io io) {
        DwgVersion v = io.v;
        if (v.from(DwgVersion.R2004)) {
            io.handles(layout, 5, "PLOTVIEW");
        }
        if (v.from(DwgVersion.R2007)) {
            io.handles(layout, 4, "VISUALSTYLE");
        }
        io.handles(layout, 4, "BLOCK", "LASTVIEWPORT");
        io.handles(layout, 5, "BASEUCS", "NAMEDUCS");
    }
}
