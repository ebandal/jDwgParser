package io.dwg.render;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.dwg.api.DwgDocument;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point2D;
import io.dwg.core.type.Point3D;
import io.dwg.entities.AbstractDwgEntity;
import io.dwg.entities.DwgDimension;
import io.dwg.entities.concrete.DwgArc;
import io.dwg.entities.concrete.DwgAttrib;
import io.dwg.entities.concrete.DwgBlockHeader;
import io.dwg.entities.concrete.DwgCircle;
import io.dwg.entities.concrete.DwgEllipse;
import io.dwg.entities.concrete.DwgFace3D;
import io.dwg.entities.concrete.DwgHatch;
import io.dwg.entities.concrete.DwgInsert;
import io.dwg.entities.concrete.DwgLayer;
import io.dwg.entities.concrete.DwgLeader;
import io.dwg.entities.concrete.DwgLine;
import io.dwg.entities.concrete.DwgLwPolyline;
import io.dwg.entities.concrete.DwgMinsert;
import io.dwg.entities.concrete.DwgMLeader;
import io.dwg.entities.concrete.DwgMText;
import io.dwg.entities.concrete.DwgPoint;
import io.dwg.entities.concrete.DwgPolyline2D;
import io.dwg.entities.concrete.DwgPolyline3D;
import io.dwg.entities.concrete.DwgPolylinePface;
import io.dwg.entities.concrete.DwgVertex2D;
import io.dwg.entities.concrete.DwgVertex3D;
import io.dwg.entities.concrete.DwgSolid;
import io.dwg.entities.concrete.DwgSpline;
import io.dwg.entities.concrete.DwgText;
import io.dwg.entities.concrete.DwgTrace;
import io.dwg.entities.concrete.DwgVertexPface;
import io.dwg.entities.concrete.DwgVertexPfaceFace;
import io.dwg.render.model.BlockHeader;
import io.dwg.render.model.Drawing;
import io.dwg.render.model.DwgObject;
import io.dwg.render.model.Layer;
import io.dwg.render.model.Linetype;
import io.dwg.render.model.entity.Arc;
import io.dwg.render.model.entity.Circle;
import io.dwg.render.model.entity.Dimension;
import io.dwg.render.model.entity.Ellipse;
import io.dwg.render.model.entity.Entity;
import io.dwg.render.model.entity.Face3d;
import io.dwg.render.model.entity.Hatch;
import io.dwg.render.model.entity.Compound;
import io.dwg.render.model.entity.InfiniteLine;
import io.dwg.render.model.entity.Insert;
import io.dwg.render.model.entity.Picture;
import io.dwg.render.model.entity.PolygonMesh;
import io.dwg.render.model.entity.Leader;
import io.dwg.render.model.entity.Line;
import io.dwg.render.model.entity.LwPolyline;
import io.dwg.render.model.entity.MLeader;
import io.dwg.render.model.entity.MText;
import io.dwg.render.model.entity.Point;
import io.dwg.render.model.entity.PolyfaceMesh;
import io.dwg.render.model.entity.PolyfaceVertex;
import io.dwg.render.model.entity.Polyline;
import io.dwg.render.model.entity.PolylineVertex;
import io.dwg.render.model.entity.ShapeFigure;
import io.dwg.render.model.entity.Solid;
import io.dwg.render.model.entity.Spline;
import io.dwg.render.model.entity.Text;
import io.dwg.render.model.entity.Viewport;
import io.dwg.render.model.entity.Wireframe;
import io.dwg.acis.AcisEdges;
import io.dwg.acis.AcisReader;

/**
 * Builds what the {@link Renderer} draws from a {@link DwgDocument} : layers, blocks and the entities of the
 * model space and of each block.
 *
 * Entities of a type the renderer does not draw are drawn by the graphics the file has for them
 * ({@link StoredGraphics}), or left out without any. An entity of a drawable type whose data
 * DwgReader could not read is left out too and counted in {@link Drawing#failedCount}.
 */
public final class DocumentDrawing {

    private DocumentDrawing() {
    }

    public static Drawing from(DwgDocument doc) {
        Builder builder = new Builder();
        for (io.dwg.entities.DwgObject o : doc.objects(io.dwg.entities.DwgObject.class)) {   // handle order
            builder.accept(o);
        }
        builder.header(doc.header()).codePage(doc.codePage());
        return builder.build();
    }

    /**
     * Builds the drawing from objects given one at a time, in the order of their handles (as
     * {@link io.dwg.api.DwgReader#stream} gives them), so a file can be drawn without keeping its
     * document.
     */
    public static final class Builder implements java.util.function.Consumer<io.dwg.entities.DwgObject> {
        private final Drawing d = new Drawing();
        private List<Entity> entities = new ArrayList<>();
        /** The entities sub-entities can belong to (block references, polylines, polyface meshes), by handle. */
        private Map<Long, Entity> parents = new HashMap<>();
        /** VERTEX handle -> { its polyline, its place there } for polylines not in the order of the handles */
        private Map<Long, long[]> vertexOrder = new HashMap<>();
        private boolean keepObjects = true;
        /** What needs objects that may come later in the file: styles and attribute definitions. */
        private List<Runnable> later = new ArrayList<>();
        private Map<Long, io.dwg.entities.concrete.DwgDimStyle> dimStyles = new HashMap<>();
        private Map<Long, io.dwg.entities.concrete.DwgMLineStyle> mlineStyles = new HashMap<>();
        private Map<Long, Text> definitions = new HashMap<>();
        private List<io.dwg.entities.concrete.DwgSortEntsTable> sortTables = new ArrayList<>();
        /** The DICTIONARYVAR values by handle, that of WIPEOUTVARIABLES under 0, and the handle of WIPEOUTFRAME. */
        private Map<Long, String> variables = new HashMap<>();
        private long wipeoutFrame;
        /** What the paths of xrefs are written with: the current layer, color, text size, style and annotation scale. */
        private long currentLayer;
        private int currentColor = Entity.COLOR_BYLAYER;
        private double textSize = 2.5;
        private long textStyle;
        private long annotationScale;
        private String xrefLabel = "Xref ";
        /** The block of the layout that was active last: its entities do not name their owner. */
        private long paperSpace;
        /** The viewports that are a paper space itself: the first of each layout. */
        private java.util.Set<Long> paperViewports = new java.util.HashSet<>();
        /** The last height used with each STYLE. */
        private Map<Long, Double> lastHeights = new HashMap<>();
        private java.util.Set<Long> annotativeStyles = new java.util.HashSet<>();
        private Map<String, Double> scales = new HashMap<>();
        /** The layers in the order of the LAYER_CONTROL. */
        private final List<Long> layerTable = new ArrayList<>();
        /** The colors of the DBCOLOR objects, and the widths of the MTEXTs (for the leaders to them). */
        private Map<Long, Integer> bookColors = new HashMap<>();
        private Map<Long, Double> textWidths = new HashMap<>();
        /** The files of the IMAGEDEF objects. */
        private Map<Long, String> imagePaths = new HashMap<>();
        private java.util.Set<Long> unloadedImages = new java.util.HashSet<>();
        /** Whether images have frames: RASTERVARIABLES. */
        private boolean imageFrames = true;
        /**
         * The way from the extension dictionary of a block reference to its SPATIAL_FILTER, and
         * from that of the filter to its XRECORD: the entry in each dictionary, and these objects.
         */
        private static final String[] FILTER_PATH = { "ACAD_FILTER", "SPATIAL", "ACAD_XREC_ROUNDTRIP" };
        private Map<Long, Long> filters = new HashMap<>();
        private Map<Long, io.dwg.entities.DwgObject> filterObjects = new HashMap<>();
        /** The LTYPE objects that stand for BYBLOCK (R13 and R14 entities point to them). */
        private java.util.Set<Long> byBlock = new java.util.HashSet<>();

        /**
         * Whether each entity keeps its object header ({@code Entity.object}: handle, type name),
         * which the comparison tools use and drawing does not. Default true.
         */
        public Builder keepObjects(boolean keep) {
            this.keepObjects = keep;
            return this;
        }

        /**
         * What the drawing's header says about the picture: LTSCALE and LWDISPLAY, the latter in
         * bit 0x0200 of FLAGS, set when it is off (spec §9). Without a header lineweights are off.
         */
        public Builder header(io.dwg.sections.header.HeaderVariables h) {
            Object flags = h == null ? null : h.get("FLAGS");
            d.lineweightsShown = flags instanceof Number && (((Number) flags).intValue() & 0x0200) == 0;
            d.paperLinetypeScale = h == null || !Boolean.FALSE.equals(h.get("PSLTSCALE"));
            double size = h == null ? 0.0 : number(h.get("TEXTSIZE"), 0.0);
            textSize = size > 0.0 ? size : textSize;
            Object style = h == null ? null : h.get("TEXTSTYLE");
            textStyle = style instanceof DwgHandleRef ? ((DwgHandleRef) style).rawHandle() : 0L;
            Object paper = h == null ? null : h.get("BLOCK_RECORD_PAPER_SPACE");
            paperSpace = paper instanceof DwgHandleRef ? ((DwgHandleRef) paper).rawHandle() : 0L;
            Object layer = h == null ? null : h.get("CLAYER");
            currentLayer = layer instanceof DwgHandleRef ? ((DwgHandleRef) layer).rawHandle() : 0L;
            Object color = h == null ? null : h.get("CECOLOR");
            currentColor = color == null ? Entity.COLOR_BYLAYER : colorIndex(color);
            return linetypeScale(h == null ? 1.0 : h.ltscale());
        }

        /** The code page of the drawing ({@link DwgDocument#codePage}), for the big fonts of its texts. */
        public Builder codePage(int codePage) {
            d.codePage = codePage;
            return this;
        }

        /**
         * What is written before the path of an external reference, whose drawing is not read; null
         * to draw nothing in its place. Default "Xref ".
         */
        public Builder xrefLabel(String label) {
            this.xrefLabel = label;
            return this;
        }

        /** The factor of all linetypes: LTSCALE of the drawing's header. Default 1. */
        public Builder linetypeScale(double scale) {
            d.linetypeScale = scale > 0.0 ? scale : 1.0;
            return this;
        }

        @Override
        public void accept(io.dwg.entities.DwgObject o) {
            if (o instanceof io.dwg.entities.concrete.DwgLayout) {
                io.dwg.entities.concrete.DwgLayout layout = (io.dwg.entities.concrete.DwgLayout) o;
                if (layout.name().equalsIgnoreCase("Model") && layout.paperSize().x() > 0 && layout.paperSize().y() > 0) {
                    d.paperWidth = layout.paperSize().x();
                    d.paperHeight = layout.paperSize().y();
                }
                if (layout.name() != null && !"Model".equals(layout.name()) && layout.blockHandle() != null) {
                    d.layouts.add(sheet(layout));
                    if (!layout.viewportHandles().isEmpty()) {
                        paperViewports.add(layout.viewportHandles().get(0).rawHandle());
                    }
                }
            } else if (o instanceof io.dwg.entities.concrete.DwgDimStyle) {
                dimStyles.put(o.handle(), (io.dwg.entities.concrete.DwgDimStyle) o);
            } else if (o instanceof io.dwg.entities.concrete.DwgLtype) {
                linetype((io.dwg.entities.concrete.DwgLtype) o);
            } else if (o instanceof io.dwg.entities.concrete.DwgSortEntsTable) {
                sortTables.add((io.dwg.entities.concrete.DwgSortEntsTable) o);
            } else if (o instanceof io.dwg.entities.concrete.DwgDictionary) {
                io.dwg.entities.concrete.DwgDictionary s = (io.dwg.entities.concrete.DwgDictionary) o;
                DwgHandleRef h = s.getEntry("WIPEOUTFRAME");
                wipeoutFrame = h == null ? wipeoutFrame : h.rawHandle();
                h = s.getEntry("CANNOSCALE");
                annotationScale = h == null ? annotationScale : h.rawHandle();
                for (String name : FILTER_PATH) {
                    if (s.getEntry(name) != null) {
                        filters.put(o.handle(), s.getEntry(name).rawHandle());
                    }
                }
            } else if (o instanceof io.dwg.entities.concrete.DwgGenericObject
                    && "SPATIAL_FILTER".equals(((io.dwg.entities.concrete.DwgGenericObject) o).className())) {
                filterObjects.put(o.handle(), o);
            } else if (o instanceof io.dwg.entities.concrete.DwgXrecord
                    && !((io.dwg.entities.concrete.DwgXrecord) o).items().isEmpty()
                    && INVERTED_CLIP.equals(((io.dwg.entities.concrete.DwgXrecord) o).items().get(0).value())) {
                filterObjects.put(o.handle(), o);
            } else if (o instanceof io.dwg.entities.concrete.DwgGenericObject
                    && "WIPEOUTVARIABLES".equals(((io.dwg.entities.concrete.DwgGenericObject) o).className())) {
                Object frame = ((io.dwg.entities.concrete.DwgGenericObject) o).value("DISPLAYFRAME");
                variables.put(0L, frame == null ? null : frame.toString());
            } else if (o instanceof io.dwg.entities.concrete.DwgGenericObject
                    && "DBCOLOR".equals(((io.dwg.entities.concrete.DwgGenericObject) o).className())) {
                Object color = ((io.dwg.entities.concrete.DwgGenericObject) o).value("COLOR");
                if (color != null) {
                    bookColors.put(o.handle(), colorIndex(color));
                }
            } else if (o instanceof io.dwg.entities.concrete.DwgGenericObject
                    && "IMAGEDEF".equals(((io.dwg.entities.concrete.DwgGenericObject) o).className())) {
                Object path = ((io.dwg.entities.concrete.DwgGenericObject) o).value("FILEPATH");
                imagePaths.put(o.handle(), path == null ? "" : path.toString());
                if (Boolean.FALSE.equals(((io.dwg.entities.concrete.DwgGenericObject) o).value("ISLOADED"))) {
                    unloadedImages.add(o.handle());
                }
            } else if (o instanceof io.dwg.entities.concrete.DwgGenericObject
                    && "RASTERVARIABLES".equals(((io.dwg.entities.concrete.DwgGenericObject) o).className())) {
                // 1 = shown; 2 = on the screen only, not in plots (settled on the samples)
                imageFrames = number(((io.dwg.entities.concrete.DwgGenericObject) o).value("DISPLAYFRAME"), 1.0) == 1.0;
            } else if (o instanceof io.dwg.entities.concrete.DwgDictionaryVar) {
                variables.put(o.handle(), ((io.dwg.entities.concrete.DwgDictionaryVar) o).varValue());
            } else if (o instanceof io.dwg.entities.concrete.DwgScale) {
                io.dwg.entities.concrete.DwgScale s = (io.dwg.entities.concrete.DwgScale) o;
                if (s.scaleName() != null && s.paperUnits() > 0.0 && s.drawingUnits() > 0.0) {
                    scales.put(s.scaleName(), s.drawingUnits() / s.paperUnits());
                }
            } else if (o instanceof io.dwg.entities.concrete.DwgMLineStyle) {
                mlineStyles.put(o.handle(), (io.dwg.entities.concrete.DwgMLineStyle) o);
            } else if (o instanceof io.dwg.entities.concrete.DwgStyle) {
                io.dwg.entities.concrete.DwgStyle s = (io.dwg.entities.concrete.DwgStyle) o;
                io.dwg.render.model.TextStyle style = new io.dwg.render.model.TextStyle();
                style.fontFile = s.fontFilename();
                style.bigFontFile = s.bigFontFilename();
                style.widthFactor = s.width() > 0.0 ? s.width() : 1.0;
                style.oblique = s.oblique();
                style.fixedHeight = s.fixedHeight();
                trueType(style, s.xData());
                d.textStyles.put(o.handle(), style);
                if (s.lastHeight() > 0.0) {
                    lastHeights.put(o.handle(), s.lastHeight());
                }
                if (isAnnotative(s.xData())) {
                    annotativeStyles.add(o.handle());
                }
            } else if (o instanceof io.dwg.entities.concrete.DwgTableControl
                    && o.objectType() == io.dwg.entities.DwgObjectType.LAYER_CONTROL) {
                for (DwgHandleRef h : ((io.dwg.entities.concrete.DwgTableControl) o).entries()) {
                    layerTable.add(h.rawHandle());
                }
            } else if (o instanceof DwgLayer) {
                d.layers.put(o.handle(), layer((DwgLayer) o));
            } else if (o instanceof DwgBlockHeader) {
                BlockHeader b = block((DwgBlockHeader) o);
                if (b != null) {
                    d.blocks.put(o.handle(), b);
                } else {
                    d.failedCount++;
                }
            } else if (o instanceof AbstractDwgEntity && ((AbstractDwgEntity) o).layerHandle() != null) {
                // an entity always has a layer; classes that only extend the entity base class do not
                d.entityCount++;
                AbstractDwgEntity a = (AbstractDwgEntity) o;
                final Entity e;
                StoredGraphics stored = null;
                try {
                    Entity own = entity(a);
                    if (own == null) {
                        stored = StoredGraphics.read(a.graphicData());
                    }
                    e = stored == null ? own : stored.entity();
                } catch (RuntimeException ex) {
                    // a drawable type whose data is missing or unusable
                    d.failedCount++;
                    return;
                }
                if (e == null) {
                    return;
                }
                common(e, a, keepObjects);
                if (stored != null) {
                    StoredGraphics graphics = stored;
                    later.add(() -> graphics.complete(
                            io.dwg.core.util.DwgStringDecoder.charsetForDwgCodePage(d.codePage), layerTable));
                }
                if (a.colorHandle() != null) {
                    // a color book color: the entity has the nearest index, the DBCOLOR the color itself
                    later.add(() -> e.color = bookColors.getOrDefault(a.colorHandle().rawHandle(), e.color));
                }
                if (o instanceof DwgMText && ((DwgMText) o).extentsWidth() > 0.0) {
                    textWidths.put(o.handle(), ((DwgMText) o).extentsWidth());
                }
                d.decodedCount++;
                entities.add(e);
                if (isParent(e)) {
                    parents.put(o.handle(), e);
                }
                if (o instanceof io.dwg.entities.AbstractDwgPolyline) {
                    vertexOrder((io.dwg.entities.AbstractDwgPolyline) o);
                }
                if (e instanceof Insert && o.xDicHandle().isPresent()) {
                    long dictionary = o.xDicHandle().get().rawHandle();
                    later.add(() -> {
                        io.dwg.entities.DwgObject f = filterObjects.get(filters.get(filters.get(dictionary)));
                        if (f instanceof io.dwg.entities.concrete.DwgGenericObject) {
                            io.dwg.entities.DwgObject x = !f.xDicHandle().isPresent() ? null
                                    : filterObjects.get(filters.get(f.xDicHandle().get().rawHandle()));
                            clip((Insert) e, (io.dwg.entities.concrete.DwgGenericObject) f,
                                    x instanceof io.dwg.entities.concrete.DwgXrecord ? (io.dwg.entities.concrete.DwgXrecord) x : null);
                        }
                    });
                }
                if (o instanceof DwgLeader) {
                    later.add(() -> leader((Leader) e, (DwgLeader) o, dimStyles, textWidths));
                } else if (o instanceof io.dwg.entities.concrete.DwgMLine) {
                    later.add(() -> mline((Compound) e, (io.dwg.entities.concrete.DwgMLine) o, mlineStyles));
                } else if (o instanceof io.dwg.entities.concrete.DwgTolerance) {
                    later.add(() -> tolerance((Compound) e, (io.dwg.entities.concrete.DwgTolerance) o, dimStyles));
                } else if (o instanceof io.dwg.entities.concrete.DwgImage) {
                    io.dwg.entities.concrete.DwgImage s = (io.dwg.entities.concrete.DwgImage) o;
                    Object definition = s.value("IMAGEDEF");
                    later.add(() -> ((Picture) e).frame = imageFrames);
                    if (definition instanceof DwgHandleRef) {
                        long h = ((DwgHandleRef) definition).rawHandle();
                        later.add(() -> {
                            ((Picture) e).loaded = !unloadedImages.contains(h);
                            imagePath((Picture) e, imagePaths.get(h));
                        });
                    }
                } else if (o instanceof DwgMLeader) {
                    later.add(() -> blockTexts((MLeader) e, (DwgMLeader) o, definitions));
                } else if (e instanceof Text && ((Text) e).definition) {
                    definitions.put(o.handle(), (Text) e);
                }
            }
        }

        private void linetype(io.dwg.entities.concrete.DwgLtype o) {
            if ("BYBLOCK".equalsIgnoreCase(o.name())) {
                byBlock.add(o.handle());
                return;
            }
            double[] dashes = new double[o.dashes().size()];
            double sum = 0.0;
            for (int i = 0; i < dashes.length; i++) {
                dashes[i] = o.dashes().get(i).length();
                sum += Math.abs(dashes[i]);
            }
            Linetype linetype = new Linetype(dashes);
            linetype.symbols = symbols(o);
            if ((dashes.length > 1 || linetype.symbols != null) && sum > 0.0 && !Double.isInfinite(sum)) {
                d.linetypes.put(o.handle(), linetype);
            }
        }

        private static Linetype.Symbol[] symbols(io.dwg.entities.concrete.DwgLtype o) {
            Linetype.Symbol[] symbols = null;
            for (int i = 0; i < o.dashes().size(); i++) {
                io.dwg.entities.concrete.DwgLtype.Dash a = o.dashes().get(i);
                boolean text = (a.shapeFlag() & io.dwg.entities.concrete.DwgLtype.SHAPE_IS_TEXT) != 0;
                if (!text && (a.shapeFlag() & io.dwg.entities.concrete.DwgLtype.SHAPE_IS_SHAPE) == 0
                        || text && a.text() == null) {
                    continue;
                }
                Linetype.Symbol s = new Linetype.Symbol();
                s.text = text ? a.text() : null;
                s.shape = a.shapeCode();
                s.styleHandle = handle(a.styleHandle());
                s.x = a.xOffset();
                s.y = a.yOffset();
                s.scale = a.scale();
                s.rotation = a.rotation();
                s.absolute = (a.shapeFlag() & io.dwg.entities.concrete.DwgLtype.SHAPE_ABSOLUTE) != 0;
                s.upright = (a.shapeFlag() & io.dwg.entities.concrete.DwgLtype.SHAPE_READABLE) != 0;
                symbols = symbols == null ? new Linetype.Symbol[o.dashes().size()] : symbols;
                symbols[i] = s;
            }
            return symbols;
        }

        private static boolean isParent(Entity e) {
            return e instanceof Insert || e instanceof PolyfaceMesh || e instanceof Polyline || e instanceof PolygonMesh;
        }

        /**
         * Puts the entities of each block in their draw order (spec §20.4.93): that of their
         * handles, or of the sort handles the block's SORTENTSTABLE gives them.
         */
        private void drawOrder() {
            Map<Long, Map<Long, Long>> orders = new HashMap<>();
            for (io.dwg.entities.concrete.DwgSortEntsTable t : sortTables) {
                BlockHeader b = d.blocks.get(t.block());
                Map<Long, Long> order = orders.computeIfAbsent(b != null && b.isModelSpace() ? 0L : t.block(), k -> new HashMap<>());
                for (int i = 0; i < t.size(); i++) {
                    order.put(t.entity(i), t.sortHandle(i));
                }
            }
            sort(d.modelSpace, orders.get(0L));
            for (Map.Entry<Long, List<Entity>> e : d.blockEntities.entrySet()) {
                sort(e.getValue(), orders.get(e.getKey()));
            }
            sortTables = new ArrayList<>();
        }

        private static void sort(List<Entity> list, Map<Long, Long> order) {
            Map<Long, Long> places = order == null ? java.util.Collections.<Long, Long>emptyMap() : order;
            list.sort(java.util.Comparator.comparingLong(e -> places.getOrDefault(e.handle, e.handle)));
        }

        private static void hideWipeoutFrames(List<Entity> list) {
            for (Entity e : list) {
                if (e instanceof io.dwg.render.model.entity.Wipeout) {
                    ((io.dwg.render.model.entity.Wipeout) e).frame = false;
                }
            }
        }

        /**
         * Completes the layouts: without the viewport that is the paper space itself, and with the
         * edges of the others. R13 and R14 have no LAYOUT objects, only one paper space.
         */
        private void layouts() {
            if (d.layouts.isEmpty()) {
                for (BlockHeader b : d.blocks.values()) {
                    if (b.handle == paperSpace && d.entitiesOf(b.handle).size() > 1) {
                        io.dwg.render.model.Layout l = new io.dwg.render.model.Layout();
                        l.name = "Layout1";
                        l.tabOrder = 1;
                        l.blockHandle = b.handle;
                        d.layouts.add(l);
                    }
                }
            }
            d.layouts.sort(java.util.Comparator.comparingInt(l -> l.tabOrder));
            for (io.dwg.render.model.Layout l : d.layouts) {
                List<Entity> list = d.entitiesOf(l.blockHandle);
                Entity paper = null;
                Map<Long, Entity> edges = new HashMap<>();
                for (Entity e : list) {
                    if (e instanceof Viewport && paperViewports.contains(e.handle)) {
                        paper = e;
                    }
                }
                for (Entity e : list) {
                    if (e instanceof Viewport) {
                        paper = paper == null ? e : paper;
                        edges.put(((Viewport) e).clipHandle, null);
                    }
                }
                for (Entity e : list) {
                    if (edges.containsKey(e.handle)) {
                        edges.put(e.handle, e);
                    }
                }
                for (Entity e : list) {
                    if (e instanceof Viewport) {
                        ((Viewport) e).clip = edges.get(((Viewport) e).clipHandle);
                    }
                }
                if (paper != null) {
                    list.remove(paper);
                }
            }
        }

        private static void showTags(List<Entity> list) {
            for (Entity e : list) {
                if (e instanceof Text && ((Text) e).definition) {
                    ((Text) e).text = ((Text) e).tag;
                }
            }
        }

        /**
         * The path of its drawing in the block of each xref, from the base point on. Settled on the
         * samples: a text on the current layer (CLAYER) in the current color (CECOLOR), in the
         * font of the current text style (TEXTSTYLE) but without its width factor, slant and fixed
         * height. It is as high as the last height of that style, which may differ from TEXTSIZE, times
         * the annotation scale (CANNOSCALE) when the style is annotative.
         */
        private void xrefPaths() {
            for (BlockHeader b : d.blocks.values()) {
                if (b.xrefPath == null) {
                    continue;
                }
                if (xrefLabel == null || !d.entitiesOf(b.handle).isEmpty()) {
                    b.xrefPath = null;
                    continue;
                }
                Text t = new Text();
                t.text = xrefLabel + b.xrefPath;
                t.insertion = b.basePoint.clone();
                t.height = lastHeights.getOrDefault(textStyle, textSize) * (annotativeStyles.contains(textStyle)
                        ? scales.getOrDefault(variables.get(annotationScale), 1.0) : 1.0);
                t.styleHandle = textStyle;
                t.color = currentColor;
                t.lineweight = Entity.LINEWEIGHT_BYLAYER;
                t.layerHandle = currentLayer;
                d.blockEntities.put(b.handle, new ArrayList<>(java.util.Collections.<Entity>singletonList(t)));
            }
        }

        /** Whether the extended data of a STYLE makes it annotative: AcadAnnotative, version 1, then 1 for yes. */
        private static boolean isAnnotative(List<io.dwg.entities.XDataRecord> data) {
            boolean in = false;
            Object last = null;
            for (io.dwg.entities.XDataRecord r : data) {
                if (r.groupCode() == 1001) {
                    in = "AcadAnnotative".equals(r.value());
                } else if (in && r.groupCode() == 1070) {
                    last = r.value();
                }
            }
            return last instanceof Number && ((Number) last).intValue() == 1;
        }

        /** Puts the vertices of the polylines whose order is not that of their handles into their order. */
        private void orderVertices() {
            Map<Long, List<Integer>> places = new HashMap<>();      // by polyline
            for (int i = 0; i < entities.size() && !vertexOrder.isEmpty(); i++) {
                long[] place = vertexOrder.get(entities.get(i).handle);
                if (place != null) {
                    places.computeIfAbsent(place[0], k -> new ArrayList<>()).add(i);
                }
            }
            for (List<Integer> list : places.values()) {
                List<Entity> vertices = new ArrayList<>();
                list.forEach(i -> vertices.add(entities.get(i)));
                vertices.sort(java.util.Comparator.comparingLong(v -> vertexOrder.get(v.handle)[1]));
                for (int i = 0; i < list.size(); i++) {
                    entities.set(list.get(i), vertices.get(i));
                }
            }
            vertexOrder = new HashMap<>();
        }

        private void vertexOrder(io.dwg.entities.AbstractDwgPolyline o) {
            List<DwgHandleRef> vertices = o.vertexHandles();
            boolean sorted = true;
            for (int i = 1; i < vertices.size() && sorted; i++) {
                sorted = vertices.get(i - 1).rawHandle() < vertices.get(i).rawHandle();
            }
            for (int i = 0; i < vertices.size() && !sorted; i++) {
                vertexOrder.put(vertices.get(i).rawHandle(), new long[] { o.handle(), i });
            }
        }

        /** The drawing of the objects given so far. */
        public Drawing build() {
            for (Runnable r : later) {
                try {
                    r.run();
                } catch (RuntimeException ex) {
                    d.failedCount++;            // drawn without what could not be worked out
                }
            }
            later = new ArrayList<>();
            // Sub-entities belong to the entity that precedes them : attributes to their block reference,
            // vertices to their polyline. When the owner handle names that entity, it is used instead.
            orderVertices();
            Entity parent = null;
            for (BlockHeader b : d.blocks.values()) {       // without a header: the only one of that name
                paperSpace = paperSpace == 0L && b.isPaperSpace() ? b.handle : paperSpace;
            }
            for (Entity e : entities) {
                if (e.ltypeFlags == 3 && byBlock.contains(e.ltypeHandle)) {
                    e.ltypeFlags = 1;
                }
                boolean attrib = e instanceof Text && ((Text) e).attribute;
                if (attrib || e instanceof PolyfaceVertex || e instanceof PolylineVertex) {
                    Entity owner = e.entMode == Entity.MODE_OWNED ? parents.get(e.ownerHandle) : null;
                    if (!isParent(owner)) {
                        owner = parent;
                    }
                    if (attrib && owner instanceof Insert) {
                        ((Insert) owner).attribs.add((Text) e);
                    } else if (e instanceof PolyfaceVertex && owner instanceof PolyfaceMesh) {
                        PolyfaceVertex v = (PolyfaceVertex) e;
                        if (v.point != null) {
                            ((PolyfaceMesh) owner).vertices.add(v.point);
                        } else {
                            ((PolyfaceMesh) owner).faces.add(v.indexes);
                        }
                    } else if (e instanceof PolylineVertex && owner instanceof PolygonMesh) {
                        PolylineVertex v = (PolylineVertex) e;
                        PolygonMesh mesh = (PolygonMesh) owner;
                        if (mesh.smooth == ((v.flags & PolylineVertex.FLAG_SPLINE_FIT) != 0)) {
                            mesh.vertices.add(v.point);
                        }
                    } else if (e instanceof PolylineVertex && owner instanceof Polyline) {
                        PolylineVertex v = (PolylineVertex) e;
                        // spline frame control points are not on the drawn curve
                        if ((v.flags & PolylineVertex.FLAG_SPLINE_FRAME) == 0) {
                            ((Polyline) owner).points.add(v.point);
                            ((Polyline) owner).bulges.add(v.bulge);
                            if (!((Polyline) owner).threeD) {
                                ((Polyline) owner).widths.add(new double[] { v.startWidth, v.endWidth });
                            }
                        }
                    }
                    continue;
                }
                if (isParent(e)) {
                    parent = e;
                }
                if (e.entMode == Entity.MODE_MODEL_SPACE) {
                    d.modelSpace.add(e);
                } else if (e.entMode == Entity.MODE_PAPER_SPACE && paperSpace != 0L) {
                    d.blockEntities.computeIfAbsent(paperSpace, k -> new ArrayList<>()).add(e);
                } else if (e.entMode == Entity.MODE_OWNED) {
                    d.blockEntities.computeIfAbsent(e.ownerHandle, k -> new ArrayList<>()).add(e);
                }
            }

            // entities that name the model space block as their owner belong to the model space too
            for (BlockHeader b : d.blocks.values()) {
                if (b.isModelSpace() && d.blockEntities.containsKey(b.handle)) {
                    d.modelSpace.addAll(d.blockEntities.remove(b.handle));
                }
            }
            layouts();
            drawOrder();
            for (io.dwg.render.model.Layout l : d.layouts) {
                l.entities = new ArrayList<>(d.entitiesOf(l.blockHandle));
            }
            xrefPaths();
            if ("0".equals(variables.get(wipeoutFrame))) {
                hideWipeoutFrames(d.modelSpace);
                d.layouts.forEach(l -> hideWipeoutFrames(l.entities));
                d.blockEntities.values().forEach(Builder::hideWipeoutFrames);
            }
            // an ATTDEF shows its tag; a block reference shows only the constant ones, with their value
            showTags(d.modelSpace);
            d.layouts.forEach(l -> showTags(l.entities));
            for (List<Entity> list : d.blockEntities.values()) {
                list.removeIf(e -> e instanceof Text && ((Text) e).definition && (((Text) e).attributeFlags & 3) != 2);
            }
            // the sub-entities are in their owners now: let go of the list and the index
            entities = new ArrayList<>();
            parents = new HashMap<>();
            return d;
        }
    }

    private static Layer layer(DwgLayer o) {
        Layer l = new Layer();
        l.handle = o.handle();
        l.name = o.name() == null ? "" : o.name();
        l.color = o.color() == null ? Entity.COLOR_BYLAYER : colorIndex(o.color());
        l.ltypeHandle = handle(o.lineTypeHandle());
        l.lineweight = (int) o.lineWeight();
        l.frozen = o.isFrozen();
        l.off = !o.isOn();
        l.plotted = o.isPlotted();
        return l;
    }

    /**
     * The sheet of a LAYOUT (spec §20.4.84): LIMMIN and LIMMAX are the edges of the paper, from the
     * corner of the area the printer can reach. Where they are not set, they come from the size and
     * the margins of the paper, which are in millimetres and before it is turned (PLOTROTATION).
     */
    private static io.dwg.render.model.Layout sheet(io.dwg.entities.concrete.DwgLayout o) {
        io.dwg.render.model.Layout l = new io.dwg.render.model.Layout();
        l.name = o.name();
        l.tabOrder = o.tabOrder();
        l.blockHandle = o.blockHandle().rawHandle();
        int units = (int) number(o.value("PAPERUNITS"), 0.0);
        l.millimetres = units == 0 ? 25.4 : 1.0;                // 0 inches, 1 millimetres, 2 pixels
        l.viewportsFirst = ((int) number(o.value("PLOTFLAGS"), 512.0) & 512) != 0;
        Point3D a = o.limitsMin(), b = o.limitsMax();
        if (a != null && b != null && b.x() > a.x() && b.y() > a.y()) {
            l.sheet = new double[] { a.x(), a.y(), b.x(), b.y() };
        } else if (o.paperSize() != null && o.paperSize().x() > 0.0 && o.paperSize().y() > 0.0) {
            boolean turned = ((int) number(o.value("PLOTROTATION"), 0.0) & 1) != 0;
            double w = turned ? o.paperSize().y() : o.paperSize().x(), h = turned ? o.paperSize().x() : o.paperSize().y();
            double left = turned ? o.marginBottom() : o.marginLeft(), bottom = turned ? o.marginLeft() : o.marginBottom();
            l.sheet = new double[] { -left / l.millimetres, -bottom / l.millimetres, (w - left) / l.millimetres,
                    (h - bottom) / l.millimetres };
        }
        return l;
    }

    /** A VIEWPORT; until R14 its view is in the extended data (application ACAD, MVIEW). */
    private static Viewport viewport(io.dwg.entities.concrete.DwgViewport s) {
        Viewport e = new Viewport();
        e.center = xyz(required(s.center()));
        e.width = s.width();
        e.height = s.height();
        if (s.value("VIEWHEIGHT") instanceof Double) {
            e.viewHeight = (Double) s.value("VIEWHEIGHT");
            e.target = coordinates(s.value("TARGET"));
            e.direction = coordinates(s.value("VIEWDIR"));
            e.twist = number(s.value("TWIST"), 0.0);
            e.viewCenter = coordinates(s.value("VIEWCENTER"));
            long status = (long) number(s.value("STATUS"), 0.0);                // DXF 90
            e.on = (status & 0x20000) == 0;
            e.perspective = (status & 1) != 0;
            e.lens = number(s.value("LENS"), 0.0);
            e.shaded = number(s.value("RENDERMODE"), 0.0) > 1.0;                // 0 and 1: lines
            e.clipHandle = s.value("CLIPBOUNDARY") instanceof DwgHandleRef
                    ? ((DwgHandleRef) s.value("CLIPBOUNDARY")).rawHandle() : 0L;
            for (DwgHandleRef h : s.frozenLayerHandles()) {
                e.frozenLayers.add(h.rawHandle());
            }
            return e;
        }
        // MVIEW { 16, target, direction, twist, view height, view center x, y, lens, front, back clip, view mode, ...
        List<Integer> integers = new ArrayList<>();
        List<Point3D> points = new ArrayList<>();
        List<Double> reals = new ArrayList<>();
        boolean in = false;
        for (io.dwg.entities.XDataRecord r : s.xData()) {
            if (r.groupCode() == 1000) {
                in |= "MVIEW".equals(r.value());
            } else if (in && r.value() instanceof Point3D) {
                points.add((Point3D) r.value());
            } else if (in && r.groupCode() == 1040) {
                reals.add(number(r.value(), 0.0));
            } else if (in && r.groupCode() == 1070) {
                integers.add((int) number(r.value(), 0.0));
            } else if (in && r.groupCode() == 1003 && r.value() instanceof DwgHandleRef) {
                e.frozenLayers.add(((DwgHandleRef) r.value()).rawHandle());
            }
        }
        if (points.size() >= 2 && reals.size() >= 4) {
            e.target = xyz(points.get(0));
            e.direction = xyz(points.get(1));
            e.twist = reals.get(0);
            e.viewHeight = reals.get(1);
            e.viewCenter = new double[] { reals.get(2), reals.get(3) };
            e.lens = reals.size() > 4 ? reals.get(4) : 0.0;
            e.perspective = integers.size() > 1 && (integers.get(1) & 1) != 0;
        } else {
            e.on = false;
        }
        return e;
    }

    private static BlockHeader block(DwgBlockHeader o) {
        if (o.basePoint() == null) {
            return null;
        }
        BlockHeader b = new BlockHeader();
        b.handle = o.handle();
        b.name = o.blockName() == null ? "" : o.blockName();
        b.anonymous = o.isAnonymous();
        b.xref = o.isXref() || o.isXrefOverlay();
        b.basePoint = xyz(o.basePoint());
        b.xrefPath = b.xref && o.isLoaded() && o.xrefPath() != null && !o.xrefPath().isEmpty() ? o.xrefPath() : null;
        return b;
    }

    // values every entity has
    private static void common(Entity e, AbstractDwgEntity a, boolean keepObject) {
        if (keepObject) {
            DwgObject object = new DwgObject();
            object.handle = a.handle();
            object.type = a.rawTypeCode();
            object.typeName = a.objectType().name();
            object.entity = true;
            e.object = object;
        }
        e.handle = a.handle();
        e.entMode = a.entityMode();
        e.color = a.color() == null ? Entity.COLOR_BYLAYER : colorIndex(a.color());
        e.ltypeFlags = a.lineTypeFlags();
        e.ltypeHandle = handle(a.lineTypeHandle());
        e.ltypeScale = a.lineTypeScale();
        e.invisible = (a.invisibility() & 1) != 0;
        e.lineweight = (int) a.lineWeight();
        e.ownerHandle = handle(a.ownerHandle());
        e.layerHandle = handle(a.layerHandle());
    }

    /** @return the entity for the renderer, or null if the renderer does not draw this type */
    private static Entity entity(AbstractDwgEntity o) {
        if (o instanceof io.dwg.entities.concrete.DwgViewport) {
            return viewport((io.dwg.entities.concrete.DwgViewport) o);
        }
        if (o instanceof DwgLine) {
            DwgLine s = (DwgLine) o;
            Line e = new Line();
            e.start = xyz(s.start());
            e.end = xyz(s.end());
            e.thickness = s.thickness();
            e.extrusion = io.dwg.entities.Extrusions.share(s.extrusion());
            return e;
        }
        if (o instanceof DwgArc) {
            DwgArc s = (DwgArc) o;
            Arc e = new Arc();
            e.center = xyz(s.center());
            e.radius = s.radius();
            e.thickness = s.thickness();
            e.extrusion = io.dwg.entities.Extrusions.share(s.extrusion());
            e.startAngle = s.startAngle();
            e.endAngle = s.endAngle();
            return e;
        }
        if (o instanceof DwgCircle) {
            DwgCircle s = (DwgCircle) o;
            Circle e = new Circle();
            e.center = xyz(s.center());
            e.radius = s.radius();
            e.thickness = s.thickness();
            e.extrusion = io.dwg.entities.Extrusions.share(s.extrusion());
            return e;
        }
        if (o instanceof DwgEllipse) {
            DwgEllipse s = (DwgEllipse) o;
            Ellipse e = new Ellipse();
            e.center = xyz(s.center());
            e.majorAxis = xyz(s.majorAxisVec());
            e.extrusion = required(io.dwg.entities.Extrusions.share(s.extrusion()));
            e.ratio = s.axisRatio();
            e.startParam = s.startParam();
            e.endParam = s.endParam();
            return e;
        }
        if (o instanceof DwgLwPolyline) {
            return lwPolyline((DwgLwPolyline) o);
        }
        if (o instanceof DwgSpline) {
            DwgSpline s = (DwgSpline) o;
            Spline e = new Spline();
            e.degree = s.degree();
            e.rational = s.isRational();
            e.closed = s.isClosed();
            e.periodic = s.isPeriodic();
            e.knots = doubles(s.knots());
            e.weights = doubles(s.weights());
            e.controlPoints = points(s.controlPoints());
            e.fitPoints = points(s.fitPoints());
            e.startTangent = s.startTangent();
            e.endTangent = s.endTangent();
            e.knotParameter = s.knotParameter();
            return e;
        }
        if (o instanceof DwgText) {
            return text((DwgText) o);
        }
        if (o instanceof DwgAttrib) {
            DwgAttrib s = (DwgAttrib) o;
            Text e = text(s.textData());
            e.attribute = true;
            e.tag = s.tag();
            e.attributeFlags = s.flags();
            return e;
        }
        if (o instanceof DwgMText) {
            DwgMText s = (DwgMText) o;
            MText e = new MText();
            e.insertion = xyz(s.location());
            e.extrusion = io.dwg.entities.Extrusions.share(s.extrusion());
            e.xAxis = s.xAxisDirection() == null ? new double[] { 1.0, 0.0, 0.0 } : xyz(s.xAxisDirection());
            e.rectWidth = s.width();
            e.styleHandle = handle(s.styleHandle());
            e.height = s.height();
            e.attachment = s.attachmentPoint();
            e.direction = s.drawingDirection();
            e.spacingStyle = s.lineSpacingStyle();
            e.spacingFactor = s.lineSpacingFactor();
            e.text = required(s.text());
            e.backgroundFlags = s.backgroundFlags();
            if (s.backgroundScale() >= 1.0) {
                e.backgroundScale = s.backgroundScale();
            }
            if (s.backgroundColor() != null) {
                e.backgroundColor = colorIndex(s.backgroundColor());
            }
            return e;
        }
        if (o instanceof io.dwg.entities.concrete.DwgShape) {
            io.dwg.entities.concrete.DwgShape s = (io.dwg.entities.concrete.DwgShape) o;
            ShapeFigure e = new ShapeFigure();
            e.insertion = xyz(s.insertionPoint());
            e.extrusion = s.extrusion();
            e.scale = s.scale();
            e.rotation = s.angle();
            e.widthFactor = number(s.value("WIDTH"), 1.0);
            e.oblique = number(s.value("OBLIQUE"), 0.0);
            e.number = (int) number(s.value("SHAPENO"), 0.0);
            e.styleHandle = s.value("STYLE") instanceof DwgHandleRef ? ((DwgHandleRef) s.value("STYLE")).rawHandle() : 0L;
            return e;
        }
        if (o instanceof DwgPoint) {
            Point e = new Point();
            e.position = xyz(((DwgPoint) o).position());
            e.thickness = ((DwgPoint) o).thickness();
            e.extrusion = ((DwgPoint) o).extrusion();
            return e;
        }
        if (o instanceof DwgFace3D) {
            DwgFace3D s = (DwgFace3D) o;
            Face3d e = new Face3d();
            for (int i = 0; i < 4; i++) {
                e.corners[i] = xyz(s.points()[i]);
            }
            e.invisibleEdges = s.invisibleEdges();
            return e;
        }
        if (o instanceof DwgSolid) {
            return solid(((DwgSolid) o).points(), io.dwg.entities.Extrusions.share(((DwgSolid) o).extrusion()), ((DwgSolid) o).thickness());
        }
        if (o instanceof DwgTrace) {
            return solid(((DwgTrace) o).points(), io.dwg.entities.Extrusions.share(((DwgTrace) o).extrusion()), ((DwgTrace) o).thickness());
        }
        if (o instanceof DwgLeader) {
            DwgLeader s = (DwgLeader) o;
            Leader e = new Leader();
            e.pathType = s.pathType();
            e.points = points(s.points());
            e.arrowhead = s.isArrowheadOn();
            e.extrusion = s.extrusion();
            return e;
        }
        if (o instanceof DwgMinsert) {
            DwgMinsert s = (DwgMinsert) o;
            Insert e = insert(s);
            e.columnCount = s.columnCount();
            e.rowCount = s.rowCount();
            e.columnSpacing = s.columnSpacing();
            e.rowSpacing = s.rowSpacing();
            return e;
        }
        if (o instanceof DwgInsert) {
            Insert e = insert((DwgInsert) o);
            e.table = o instanceof io.dwg.entities.concrete.DwgTable;   // an INSERT of its "*T" block
            return e;
        }
        if (o instanceof DwgMLeader) {
            return mleader((DwgMLeader) o);
        }
        if (o instanceof DwgDimension) {
            Dimension e = new Dimension();
            e.blockHandle = handle(((DwgDimension) o).blockHandle());
            if (o instanceof io.dwg.entities.AbstractDwgDimension) {
                io.dwg.entities.AbstractDwgDimension s = (io.dwg.entities.AbstractDwgDimension) o;
                e.extrusion = s.extrusion();
                e.elevation = s.textMidpoint() == null ? 0.0 : s.textMidpoint().z();
            }
            return e;
        }
        if (o instanceof DwgPolylinePface) {
            DwgPolylinePface s = (DwgPolylinePface) o;
            PolyfaceMesh e = new PolyfaceMesh();
            e.numVertices = s.numVertices();
            e.numFaces = s.numFaces();
            return e;
        }
        if (o instanceof DwgVertexPface) {
            PolyfaceVertex e = new PolyfaceVertex();
            e.point = xyz(((DwgVertexPface) o).location());
            return e;
        }
        if (o instanceof DwgPolyline2D) {
            DwgPolyline2D s = (DwgPolyline2D) o;
            Polyline e = new Polyline();
            e.closed = s.isClosed();
            e.plinegen = (s.flags() & 0x80) != 0;
            e.elevation = s.elevation();
            e.extrusion = required(io.dwg.entities.Extrusions.share(s.extrusion()));
            return e;
        }
        if (o instanceof DwgPolyline3D) {
            DwgPolyline3D s = (DwgPolyline3D) o;
            Polyline e = new Polyline();
            e.threeD = true;
            e.closed = s.isClosed();
            return e;
        }
        if (o instanceof DwgVertex2D) {
            DwgVertex2D s = (DwgVertex2D) o;
            PolylineVertex e = new PolylineVertex();
            e.point = xyz(s.location());
            e.bulge = s.bulge();
            e.startWidth = s.startWidth();
            e.endWidth = s.endWidth();
            e.flags = s.flags();
            return e;
        }
        if (o instanceof DwgVertex3D) {
            DwgVertex3D s = (DwgVertex3D) o;
            PolylineVertex e = new PolylineVertex();
            e.point = xyz(s.location());
            e.flags = s.flags();
            return e;
        }
        if (o instanceof DwgVertexPfaceFace) {
            DwgVertexPfaceFace s = (DwgVertexPfaceFace) o;
            PolyfaceVertex e = new PolyfaceVertex();
            e.indexes = new int[] { s.vertex1Index(), s.vertex2Index(), s.vertex3Index(), s.vertex4Index() };
            return e;
        }
        if (o instanceof DwgHatch) {
            return hatch((DwgHatch) o);
        }
        if (o instanceof io.dwg.entities.concrete.DwgXLine) {
            io.dwg.entities.concrete.DwgXLine s = (io.dwg.entities.concrete.DwgXLine) o;
            return infinite(s.start(), s.direction(), false);
        }
        if (o instanceof io.dwg.entities.concrete.DwgRay) {
            io.dwg.entities.concrete.DwgRay s = (io.dwg.entities.concrete.DwgRay) o;
            return infinite(s.start(), s.direction(), true);
        }
        if (o instanceof io.dwg.entities.concrete.DwgTolerance) {
            required(((io.dwg.entities.concrete.DwgTolerance) o).insertionPoint());
            return new Compound();              // its size needs the DIMSTYLE: see tolerance
        }
        if (o instanceof io.dwg.entities.concrete.DwgMLine) {
            return new Compound();              // its lines need the MLINESTYLE: see mline
        }
        if (o instanceof io.dwg.entities.concrete.DwgImage) {
            io.dwg.entities.concrete.DwgImage s = (io.dwg.entities.concrete.DwgImage) o;
            int display = (int) number(s.value("DISPLAYPROPS"), 7);
            Picture e = picture(s.insertionPoint(), s.uVector(), s.vVector(), s.width(), s.height(),
                    s.clippingState() != 0 && (display & 4) != 0 ? s.value("CLIPBOUNDARY") : null);
            e.clipInverted = e.clip != null && Boolean.TRUE.equals(s.value("CLIPMODE"));
            e.shown = (display & 1) != 0;
            e.shownTurned = (display & 2) != 0;
            e.transparent = (display & 8) != 0;
            e.brightness = (int) number(s.value("BRIGHTNESS"), 50);
            e.contrast = (int) number(s.value("CONTRAST"), 50);
            e.fade = (int) number(s.value("FADE"), 0);
            e.parts.add(e.outline(e.width, e.height));      // the path is added with the IMAGEDEF: see imagePath
            return e;
        }
        if (o instanceof io.dwg.entities.concrete.DwgWipeout) {
            io.dwg.entities.concrete.DwgWipeout s = (io.dwg.entities.concrete.DwgWipeout) o;
            io.dwg.render.model.entity.Wipeout e = new io.dwg.render.model.entity.Wipeout();
            boolean clipped = s.clippingState() != 0;
            e.wires.addAll(imageFrame(s.insertionPoint(), s.uVector(), s.vVector(), s.width(), s.height(),
                    clipped ? s.value("CLIPBOUNDARY") : null).wires);
            if (clipped && Boolean.TRUE.equals(s.value("CLIPMODE"))) {
                // the outside of the boundary: not yet checked against a file
                e.wires.addAll(imageFrame(s.insertionPoint(), s.uVector(), s.vVector(), s.width(), s.height(), null).wires);
            }
            e.masks = ((int) number(s.value("DISPLAYPROPS"), 1) & 1) != 0;
            return e;
        }
        if (o instanceof io.dwg.entities.concrete.DwgAttdef) {
            io.dwg.entities.concrete.DwgAttdef s = (io.dwg.entities.concrete.DwgAttdef) o;
            Text e = text(s.textData());
            e.definition = true;
            e.styleHandle = handle(s.styleHandle());        // the text data of an ATTDEF has no style
            e.tag = s.tag() == null ? "" : s.tag();
            e.attributeFlags = s.flags();
            return e;
        }
        if (o instanceof io.dwg.entities.concrete.DwgPolylineMesh) {
            io.dwg.entities.concrete.DwgPolylineMesh s = (io.dwg.entities.concrete.DwgPolylineMesh) o;
            PolygonMesh e = new PolygonMesh();
            e.smooth = s.curveType() != 0;
            e.m = e.smooth ? s.mDensity() : s.mVertexCount();
            e.n = e.smooth ? s.nDensity() : s.nVertexCount();
            e.mClosed = (s.flags() & 1) != 0;   // DXF 70: 1 closed in M, 32 closed in N
            e.nClosed = (s.flags() & 32) != 0;
            return e;
        }
        if (o instanceof io.dwg.entities.concrete.DwgVertexMesh) {
            io.dwg.entities.concrete.DwgVertexMesh s = (io.dwg.entities.concrete.DwgVertexMesh) o;
            PolylineVertex e = new PolylineVertex();
            e.point = xyz(s.location());
            e.flags = s.flags();
            return e;
        }
        if (o instanceof io.dwg.entities.AbstractDwgAcisEntity) {
            return wireframe((io.dwg.entities.AbstractDwgAcisEntity) o);
        }
        return null;
    }

    static LwPolyline lwPolyline(DwgLwPolyline s) {
        LwPolyline e = new LwPolyline();
        e.flag = s.flags();
        e.constWidth = s.constantWidth();
        e.elevation = s.elevation();
        e.thickness = s.thickness();
        e.extrusion = required(io.dwg.entities.Extrusions.share(s.extrusion()));
        e.points = new double[s.vertices().size()][];
        for (int i = 0; i < e.points.length; i++) {
            e.points[i] = xy(s.vertices().get(i));
        }
        e.bulges = new double[s.bulges().size()];
        for (int i = 0; i < e.bulges.length; i++) {
            e.bulges[i] = s.bulges().get(i);
        }
        e.widths = s.widths().toArray(new double[0][]);
        return e;
    }

    private static InfiniteLine infinite(Point3D base, Point3D direction, boolean ray) {
        InfiniteLine e = new InfiniteLine();
        e.base = xyz(base);
        e.direction = xyz(direction);
        e.ray = ray;
        return e;
    }

    /** The outline of a WIPEOUT, which is an IMAGE without a picture (spec §20.4.80). */
    private static Wireframe imageFrame(Point3D at, double[] u, double[] v, double width, double height, Object clip) {
        return picture(at, u, v, width, height, clip).outline(width, height);
    }

    /** The clip boundary is in pixels; two points are a rectangle. */
    private static Picture picture(Point3D at, double[] u, double[] v, double width, double height, Object clip) {
        List<double[]> pixels = new ArrayList<>();
        if (clip instanceof List) {
            for (Object p : (List<?>) clip) {
                double[] q = coordinates(p);
                if (q != null) {
                    pixels.add(q);
                }
            }
        }
        Picture e = new Picture();
        e.origin = xyz(at);
        e.u = u;
        e.v = v;
        e.width = width;
        e.height = height;
        if (pixels.size() == 2) {
            double[] a = pixels.get(0), b = pixels.get(1);
            e.clip = new double[][] { a, { b[0], a[1] }, b, { a[0], b[1] } };
        } else if (pixels.size() > 2) {
            e.clip = pixels.toArray(new double[0][]);
        }
        return e;
    }

    /**
     * The path of its file in the frame of an IMAGE, for when the file is not found. Settled on
     * the samples: in Arial, as high as the width of the whole image divided by the number of
     * letters, along the U vector and round the middle of the whole image, clipped or not.
     */
    private static void imagePath(Picture e, String path) {
        double[] u = e.u, v = e.v;
        double width = e.width * Math.hypot(u[0], u[1]);
        double area = u[0] * v[1] - u[1] * v[0];
        e.path = path == null ? "" : path;
        if (path == null || path.isEmpty() || !(width > 0.0) || area == 0.0) {
            return;
        }
        Text t = new Text();
        t.text = path.replace('/', '\\');
        t.height = width / path.length();
        t.rotation = Math.atan2(u[1], u[0]);
        t.hAlign = 1;
        t.lowered = area > 0.0 ? 0.5 : -0.5;
        t.alignment = new double[] { e.origin[0] + (u[0] * e.width + v[0] * e.height) / 2.0,
                e.origin[1] + (u[1] * e.width + v[1] * e.height) / 2.0 };
        t.insertion = t.alignment;
        t.style = new io.dwg.render.model.TextStyle();
        t.style.fontFamily = "Arial";
        t.style.fontFile = "arial.ttf";
        e.parts.add(t);
    }

    /**
     * What a LEADER takes from the entity (R13, R14), its overrides or its DIMSTYLE: the size and
     * block of its arrow head, and the hook line to its annotation.
     */
    private static void leader(Leader e, DwgLeader s, Map<Long, io.dwg.entities.concrete.DwgDimStyle> styles,
                               Map<Long, Double> textWidths) {
        Object h = s.value("DIMSTYLE");
        io.dwg.entities.concrete.DwgDimStyle style = h instanceof DwgHandleRef
                ? styles.get(((DwgHandleRef) h).rawHandle()) : null;
        Map<Integer, Object> own = styleOverrides(s);
        double scale = number(own.get(40), style == null ? 1.0 : style.scale());
        scale = scale > 0.0 ? scale : 1.0;
        double size = number(s.value("DIMASZ"), number(own.get(41), style == null ? 0.18 : style.arrowSize())) * scale;
        if (s.isArrowheadOn()) {
            Object block = own.getOrDefault(341, style == null ? null : style.get("DIMLDRBLK"));
            e.arrowSize = size;
            e.arrowBlock = block instanceof DwgHandleRef ? ((DwgHandleRef) block).rawHandle()
                    : block instanceof Long ? (Long) block : 0L;
        }
        Object annotation = s.value("ASSOCIATED");
        Double width = annotation instanceof DwgHandleRef ? textWidths.get(((DwgHandleRef) annotation).rawHandle()) : null;
        double gap = Math.abs(number(own.get(147), style == null ? 0.09 : number(style.get("DIMGAP"), 0.09))) * scale;
        boolean above = number(own.get(77), style == null ? 0.0 : number(style.get("DIMTAD"), 0.0)) != 0.0;
        hookLine(e, s, size, above && width != null ? gap + width : 0.0);
    }

    // spec §20.4.47: the annotation types that get a hook line
    private static final int ANNOTATION_MTEXT = 0;
    private static final int ANNOTATION_TOLERANCE = 1;
    /** The last segment of a leader closer to its x direction than this (15 degrees) needs no hook line. */
    private static final double HOOK_SINE = Math.sin(Math.toRadians(15.0));

    /**
     * The end of a straight LEADER at its annotation, which the file does not have as points: a
     * piece as long as the arrow head along the x direction, and with text above the line a line
     * {@code under} it. On which side the text is (HOOKLINEONXDIR): only the side opposite to the
     * x direction has been checked against a file.
     */
    private static void hookLine(Leader e, DwgLeader s, double size, double under) {
        int n = e.points.length;
        Object type = s.value("ANNOTTYPE");
        double[] x = coordinates(s.value("XDIRECTION"));
        if (n < 2 || e.pathType == 1 || x == null || !(size > 0.0) || !(type instanceof Integer)
                || (Integer) type != ANNOTATION_MTEXT && (Integer) type != ANNOTATION_TOLERANCE) {
            return;
        }
        double length = Math.hypot(x[0], x[1]);
        double[] end = e.points[n - 1], before = e.points[n - 2];
        double dx = end[0] - before[0], dy = end[1] - before[1], segment = Math.hypot(dx, dy);
        if (!(length > 0.0) || !(segment > 0.0)) {
            return;
        }
        double side = Boolean.TRUE.equals(s.value("HOOKLINEONXDIR")) ? -1.0 : 1.0;      // towards the annotation
        double ux = x[0] / length * side, uy = x[1] / length * side;
        List<double[]> points = new ArrayList<>(Arrays.asList(e.points));
        if (Math.abs(dx * uy - dy * ux) / segment > HOOK_SINE) {
            points.add(n - 1, new double[] { end[0] - ux * size, end[1] - uy * size, end[2] });
        }
        if (under > 0.0) {
            points.add(new double[] { end[0] + ux * under, end[1] + uy * under, end[2] });
        }
        if (points.size() > n) {
            e.filePoints = e.points;
            e.points = points.toArray(new double[0][]);
        }
    }

    /** The DIMSTYLE values an entity has of its own: pairs of a group code (1070) and a value after "DSTYLE". */
    private static Map<Integer, Object> styleOverrides(AbstractDwgEntity s) {
        Map<Integer, Object> own = new HashMap<>();
        Object code = null;
        boolean found = false;
        for (io.dwg.entities.XDataRecord x : s.xData()) {
            if ("DSTYLE".equals(x.value())) {
                found = true;
            } else if (found && x.groupCode() != 1002) {
                if (code == null) {
                    code = x.value();
                } else {
                    own.put((int) number(code, 0), x.value());
                    code = null;
                }
            }
        }
        return own;
    }

    /** The frame of a TOLERANCE, sized by its DIMSTYLE (DIMTXT, DIMSCALE) or its overrides. */
    private static void tolerance(Compound e, io.dwg.entities.concrete.DwgTolerance s,
                                  Map<Long, io.dwg.entities.concrete.DwgDimStyle> styles) {
        Object h = s.value("DIMSTYLE");
        io.dwg.entities.concrete.DwgDimStyle style = h instanceof DwgHandleRef ? styles.get(((DwgHandleRef) h).rawHandle()) : null;
        Map<Integer, Object> own = styleOverrides(s);
        double scale = number(own.get(40), style == null ? 1.0 : style.scale());
        if (!(scale > 0.0)) {
            scale = 1.0;
        }
        double height = number(own.get(140), style == null ? 0.18 : number(style.get("DIMTXT"), 0.18)) * scale;
        // R13 and R14 keep the height it was made with, 0 in the samples; others: not yet checked against a file
        if (number(s.value("HEIGHT"), 0.0) > 0.0) {
            height = number(s.value("HEIGHT"), height);
        }
        if (!(height > 0.0) || s.toleranceText() == null) {
            return;
        }
        int lines = own.containsKey(176) ? (int) number(own.get(176), 0) : style == null ? 0 : colorIndex(style.get("DIMCLRD"));
        int text = own.containsKey(178) ? (int) number(own.get(178), 0) : style == null ? 0 : colorIndex(style.get("DIMCLRT"));
        ToleranceFrame.add(e, s.toleranceText(), xyz(s.insertionPoint()),
                s.direction() == null ? new double[] { 1.0, 0.0, 0.0 } : s.direction(), height, lines, text);
    }

    // MLINESTYLE flags as the DWG file stores them (spec §20.4.73)
    private static final int MLINE_FILL = 2;
    private static final int MLINE_START_ROUND = 32;
    private static final int MLINE_END_ROUND = 512;
    private static final int MLINE_JOINTS = 1;
    private static final int MLINE_START_CAP = 16;
    private static final int MLINE_END_CAP = 256;

    /**
     * The lines of an MLINE (spec §20.4.50). The first parameter of an element at a vertex is its
     * distance along the miter; the others are distances along the segment where the element
     * starts, stops, starts again ...; it goes on to the next vertex after the last start.
     */
    private static void mline(Compound e, io.dwg.entities.concrete.DwgMLine s,
                              Map<Long, io.dwg.entities.concrete.DwgMLineStyle> styles) {
        List<io.dwg.entities.concrete.DwgMLine.Vertex> v = s.vertexData();
        if (v.isEmpty()) {
            return;
        }
        io.dwg.entities.concrete.DwgMLineStyle style = s.mlineStyleHandle() == null ? null
                : styles.get(s.mlineStyleHandle().rawHandle());
        boolean closed = (s.openClosed() & 2) != 0;
        int elements = v.get(0).segmentParameters().size();
        for (int k = 0; k < elements; k++) {
            Wireframe lines = new Wireframe();
            if (style != null && k < style.lines().size()) {
                int color = colorIndex(style.lines().get(k).color());
                lines.color = color == Entity.COLOR_BYLAYER ? Entity.COLOR_BYBLOCK : color;
            }
            for (int i = 0; i + 1 < v.size() + (closed ? 1 : 0); i++) {
                double[] a = onMiter(v.get(i), k);
                double[] b = onMiter(v.get((i + 1) % v.size()), k);
                if (a == null || b == null) {
                    continue;
                }
                double length = Math.sqrt(square(b[0] - a[0]) + square(b[1] - a[1]) + square(b[2] - a[2]));
                double[] t = v.get(i).segmentParameters().get(k);
                for (int j = 1; j < Math.max(t.length, 2) && length > 0.0; j += 2) {
                    double from = j < t.length ? t[j] : 0.0;
                    double to = j + 1 < t.length ? t[j + 1] : length;
                    lines.wires.add(new double[][] { between(a, b, from / length), between(a, b, to / length) });
                }
            }
            e.parts.add(lines);
        }
        int flags = style == null ? 0 : style.flags();
        Wireframe across = new Wireframe();
        double[][] lows = new double[v.size()][], highs = new double[v.size()][];
        for (int i = 0; i < v.size(); i++) {
            boolean first = !closed && i == 0, last = !closed && i == v.size() - 1;
            double[] low = null, high = null;
            double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
            for (int k = 0; k < elements; k++) {
                double[] p = onMiter(v.get(i), k);
                if (p != null) {
                    double at = v.get(i).segmentParameters().get(k)[0];
                    if (at < min) {
                        min = at;
                        low = p;
                    }
                    if (at > max) {
                        max = at;
                        high = p;
                    }
                }
            }
            if (low == null || !(max > min)) {
                continue;
            }
            lows[i] = low;
            highs[i] = high;
            if ((flags & (first ? MLINE_START_CAP : last ? MLINE_END_CAP : MLINE_JOINTS)) != 0) {
                across.wires.add(new double[][] { low, high });
            }
            // round caps: not yet checked against a file
            if (first && (flags & MLINE_START_ROUND) != 0) {
                across.wires.add(halfCircle(low, high, v.get(i).direction(), -1));
            }
            if (last && (flags & MLINE_END_ROUND) != 0) {
                across.wires.add(halfCircle(low, high, v.get(i).direction(), 1));
            }
        }
        if ((flags & MLINE_FILL) != 0) {
            int fill = colorIndex(style.fillColor());
            for (int i = 0; i + 1 < v.size() + (closed ? 1 : 0); i++) {
                int j = (i + 1) % v.size();
                if (lows[i] != null && lows[j] != null) {
                    Solid quad = new Solid();
                    quad.corners = new double[][] { lows[i], lows[j], highs[i], highs[j] };
                    quad.extrusion = new double[] { 0.0, 0.0, 1.0 };
                    quad.color = fill == Entity.COLOR_BYLAYER ? Entity.COLOR_BYBLOCK : fill;
                    e.parts.add(0, quad);           // behind the lines
                }
            }
        }
        if (!across.wires.isEmpty()) {
            e.parts.add(across);
        }
    }

    /** From {@code a} to {@code b} round their middle, on the side of {@code sign} times the direction. */
    private static double[][] halfCircle(double[] a, double[] b, Point3D direction, int sign) {
        double r = Math.hypot(b[0] - a[0], b[1] - a[1]) / 2;
        double length = Math.hypot(direction.x(), direction.y());
        double k = length > 0.0 ? sign * r / length : 0.0;
        double[][] arc = new double[17][];
        for (int i = 0; i < arc.length; i++) {
            double t = Math.PI * i / (arc.length - 1);
            double[] p = between(a, b, (1.0 - Math.cos(t)) / 2);
            arc[i] = new double[] { p[0] + direction.x() * k * Math.sin(t), p[1] + direction.y() * k * Math.sin(t), p[2] };
        }
        return arc;
    }

    private static double[] onMiter(io.dwg.entities.concrete.DwgMLine.Vertex v, int element) {
        if (element >= v.segmentParameters().size() || v.segmentParameters().get(element).length == 0) {
            return null;
        }
        double d = v.segmentParameters().get(element)[0];
        return new double[] { v.point().x() + v.miter().x() * d, v.point().y() + v.miter().y() * d,
                v.point().z() + v.miter().z() * d };
    }

    private static double[] between(double[] a, double[] b, double t) {
        return new double[] { a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t };
    }

    private static double square(double d) {
        return d * d;
    }

    /** The attribute texts of a MULTILEADER's block: each label takes the place and look of its ATTDEF. */
    private static void blockTexts(MLeader e, DwgMLeader s, Map<Long, Text> definitions) {
        Object labels = s.value("BLOCKLABELS");
        if (e.blockHandle == 0L || !(labels instanceof List)) {
            return;
        }
        for (Object o : (List<?>) labels) {
            Object h = ((Map<?, ?>) o).get("ATTDEF");
            Object text = ((Map<?, ?>) o).get("TEXT");
            Text d = h instanceof io.dwg.core.type.DwgHandleRef
                    ? definitions.get(((io.dwg.core.type.DwgHandleRef) h).rawHandle()) : null;
            if (d == null || !(text instanceof String) || (d.attributeFlags & 1) != 0) {
                continue;
            }
            Text t = new Text();
            t.layerHandle = d.layerHandle;
            t.color = d.color;
            t.elevation = d.elevation;
            t.insertion = d.insertion;
            t.alignment = d.alignment;
            t.extrusion = d.extrusion;
            t.oblique = d.oblique;
            t.rotation = d.rotation;
            t.height = d.height;
            t.widthFactor = d.widthFactor;
            t.styleHandle = d.styleHandle;
            t.generation = d.generation;
            t.hAlign = d.hAlign;
            t.vAlign = d.vAlign;
            t.text = (String) text;
            e.blockTexts.add(t);
        }
    }

    private static Insert insert(DwgInsert s) {
        Insert e = new Insert();
        e.insertion = xyz(s.insertionPoint());
        e.scale = new double[] { s.xScale(), s.yScale(), s.zScale() };
        e.rotation = s.rotation();
        e.extrusion = io.dwg.entities.Extrusions.share(s.extrusion());
        e.hasAttribs = s.hasAttribs();
        e.blockHandle = handle(s.blockHeaderHandle());
        return e;
    }

    /**
     * Gives a block reference the boundary of its SPATIAL_FILTER (spec §20.4.94), in the coordinates
     * of the block, unless it is off. CLIPTRANSFORM goes from WCS to the coordinates of the boundary
     * and INVERSEBLOCKTRANSFORM from WCS to those of the block, both as they were when the block
     * reference was clipped: what is clipped stays the same when it is moved or turned later. The
     * front and back clip distances are not used.
     *
     * <p>An inverted boundary is stored as a closed way round it and round the block, for programs
     * that do not know inverted ones. An XRECORD of the filter has the boundary itself, and the way
     * once more to tell that it was not changed since (not in the specification: from the samples).
     */
    private static void clip(Insert e, io.dwg.entities.concrete.DwgGenericObject o, io.dwg.entities.concrete.DwgXrecord roundTrip) {
        Object points = o.value("CLIPBOUNDARY"), inverse = o.value("INVERSEBLOCKTRANSFORM"), clip = o.value("CLIPTRANSFORM");
        if (!(points instanceof List) || !(inverse instanceof double[]) || !(clip instanceof double[])
                || Integer.valueOf(0).equals(o.value("DISPLAYBOUNDARY"))) {
            return;
        }
        List<double[]> p = new ArrayList<>();
        for (Object q : (List<?>) points) {
            p.add(new double[] { ((Point3D) q).x(), ((Point3D) q).y() });
        }
        boolean inverted = false;
        if (roundTrip != null) {
            List<double[]> own = listOf(roundTrip, INVERTED_CLIP), way = listOf(roundTrip, INVERTED_CLIP + "_COMPARE");
            inverted = own.size() >= 2 && way.size() == p.size();
            for (int i = 0; inverted && i < p.size(); i++) {
                inverted = java.util.Arrays.equals(p.get(i), way.get(i));
            }
            p = inverted ? own : p;
        }
        if (p.size() == 2) {                        // the corners of a rectangle
            double[] a = p.get(0), b = p.get(1);
            p.add(1, new double[] { b[0], a[1] });
            p.add(new double[] { a[0], b[1] });
        }
        java.awt.geom.AffineTransform t = plane((double[]) inverse);
        try {
            t.concatenate(plane((double[]) clip).createInverse());
        } catch (java.awt.geom.NoninvertibleTransformException ex) {
            return;
        }
        if (p.size() < 3) {
            return;
        }
        e.clip = p.toArray(new double[0][]);
        for (double[] q : e.clip) {
            t.transform(q, 0, q, 0, 1);
        }
        e.clipInverted = inverted;
    }

    private static final String INVERTED_CLIP = "ACAD_INVERTEDCLIP_ROUNDTRIP";

    /** The points (group code 10) an XRECORD has after the name {@code list} (group code 102). */
    private static List<double[]> listOf(io.dwg.entities.concrete.DwgXrecord o, String list) {
        List<double[]> p = new ArrayList<>();
        boolean in = false;
        for (io.dwg.entities.XDataRecord item : o.items()) {
            if (item.groupCode() == 102) {
                in = list.equals(item.value());
            } else if (in && item.value() instanceof Point3D) {
                p.add(new double[] { ((Point3D) item.value()).x(), ((Point3D) item.value()).y() });
            }
        }
        return p;
    }

    /** What a matrix of three rows of four does in the XY plane. */
    private static java.awt.geom.AffineTransform plane(double[] m) {
        return new java.awt.geom.AffineTransform(m[0], m[4], m[1], m[5], m[3], m[7]);
    }

    /** MULTILEADER (spec §20.4.48): leader lines from ROOTS/LINES, content from the context (§20.4.86). */
    private static MLeader mleader(DwgMLeader s) {
        MLeader e = new MLeader();
        Map<String, Object> c = s.context();
        for (Map<String, Object> root : s.leaderRoots()) {
            leaderLines(e, s, root);
        }
        if (Boolean.TRUE.equals(c.get("HASTEXT"))) {
            String text = s.text();
            double h = number(c.get("TEXTHEIGHT"), 0.0);
            double[] loc = coordinates(c.get("LOCATION"));
            if (text != null && !text.isEmpty() && h > 0.0 && loc != null) {
                MText t = new MText();
                t.color = colorIndex(c.get("TEXTCOLOR"));
                t.insertion = loc;
                double rot = number(c.get("ROTATION"), 0.0);
                double[] dir = coordinates(c.get("TEXTDIRECTION"));
                t.xAxis = dir != null && (dir[0] != 0.0 || dir[1] != 0.0) ? dir
                        : new double[] { Math.cos(rot), Math.sin(rot), 0.0 };
                t.height = h;
                Object style = c.get("TEXTSTYLE");
                t.styleHandle = style instanceof DwgHandleRef ? ((DwgHandleRef) style).rawHandle() : 0L;
                t.rectWidth = number(c.get("WIDTH"), 0.0);
                int align = (int) number(c.get("TEXTALIGN"), 0.0);
                t.attachment = 1 + (align == 1 ? 1 : align == 2 ? 2 : 0);
                t.direction = (int) number(c.get("FLOWDIRECTION"), 0.0);
                t.spacingStyle = (int) number(c.get("LINESPACINGSTYLE"), 1.0);
                t.spacingFactor = number(c.get("LINESPACINGFACTOR"), 1.0);
                t.text = text;
                e.text = t;
                if (Boolean.TRUE.equals(s.value("TEXTFRAME"))) {
                    e.frameGap = Math.max(0.0, number(c.get("LANDINGGAP"), 0.0));
                    e.contentBase = coordinates(c.get("BASE"));
                }
            }
        } else if (Boolean.TRUE.equals(c.get("HASBLOCK"))) {
            Object block = c.get("BLOCK");
            if (block instanceof io.dwg.core.type.DwgHandleRef) {
                e.blockHandle = ((io.dwg.core.type.DwgHandleRef) block).rawHandle();
            }
            e.blockColor = colorIndex(c.get("BLOCKCOLOR"));
            Object matrix = c.get("BLOCKMATRIX");
            if (matrix instanceof double[] && ((double[]) matrix).length == 16) {
                double[] a = (double[]) matrix;
                // some files leave the matrix zero: the location, scale and rotation hold the values
                if (a[0] * a[5] - a[1] * a[4] != 0.0) {
                    e.blockMatrix = a;
                }
            }
            e.blockLocation = coordinates(c.get("BLOCKLOCATION"));
            double[] scale = coordinates(c.get("BLOCKSCALE"));
            if (scale != null) {
                e.blockScale = scale;
            }
            e.blockRotation = number(c.get("BLOCKROTATION"), 0.0);
        }
        return e.lines.isEmpty() && e.text == null && e.blockHandle == 0L ? null : e;
    }

    // override flags of a leader line (spec §20.4.86, R2010+)
    private static final int LINE_OVERRIDES_TYPE = 1;
    private static final int LINE_OVERRIDES_COLOR = 2;
    private static final int LINE_OVERRIDES_ARROW_SIZE = 16;
    private static final int LINE_OVERRIDES_LINEWEIGHT = 8;
    private static final int LINE_OVERRIDES_ARROW = 32;

    /**
     * The lines of one leader root. POINTS holds the arrow end and the bends; the other end is the
     * root's connection point, from where the landing (dogleg) goes to the content. A straight line
     * without a dogleg goes to the end of the landing at once, and so does a spline, always, which
     * arrives there in the direction of the landing (settled on the samples).
     */
    private static void leaderLines(MLeader e, DwgMLeader s, Map<String, Object> root) {
        Object lines = root.get("LINES");
        double[] connection = coordinates(root.get("CONNECTION"));
        if (!(lines instanceof List) || connection == null) {
            return;
        }
        int type = (int) number(s.value("LEADERTYPE"), 1.0);
        int color = colorIndex(s.value("LEADERCOLOR"));
        double[] direction = coordinates(root.get("DIRECTION"));
        double distance = number(root.get("LANDINGDISTANCE"), 0.0);
        double[] end = direction == null ? connection : new double[] { connection[0] + direction[0] * distance,
                connection[1] + direction[1] * distance, connection[2] + direction[2] * distance };
        boolean dogleg = Boolean.TRUE.equals(s.value("DOGLEG"));
        boolean bent = false;
        for (Object o : (List<?>) lines) {
            if (!(o instanceof Map) || !(((Map<?, ?>) o).get("POINTS") instanceof List)) {
                continue;
            }
            Map<?, ?> line = (Map<?, ?>) o;
            int overrides = (int) number(line.get("OVERRIDES"), 0.0);
            int lineType = (overrides & LINE_OVERRIDES_TYPE) != 0 ? (int) number(line.get("LEADERTYPE"), type) : type;
            if (lineType == 0) {
                continue;                       // an invisible leader
            }
            List<double[]> points = new ArrayList<>();
            for (Object p : (List<?>) line.get("POINTS")) {
                double[] q = coordinates(p);
                if (q != null) {
                    points.add(q);
                }
            }
            if (points.isEmpty()) {
                continue;
            }
            boolean spline = lineType == 2;
            points.add(dogleg && !spline ? connection : end);
            bent |= dogleg && !spline;
            Leader l = leader(points, spline ? 1 : 0,
                    (overrides & LINE_OVERRIDES_COLOR) != 0 ? colorIndex(line.get("COLOR")) : color);
            l.lineweight = Lineweights.index((overrides & LINE_OVERRIDES_LINEWEIGHT) != 0
                    ? line.get("LINEWEIGHT") : s.value("LINEWEIGHT"));
            // the size in the context includes the overall scale; that of a line is taken without it:
            // not yet checked against a file
            l.arrowSize = (overrides & LINE_OVERRIDES_ARROW_SIZE) != 0
                    ? number(line.get("ARROWSIZE"), 0.0) * number(s.context().get("SCALE"), 1.0)
                    : number(s.context().get("ARROWSIZE"), 0.0);
            Object arrow = (overrides & LINE_OVERRIDES_ARROW) != 0 ? line.get("ARROWHEAD") : s.value("ARROWHEAD");
            l.arrowBlock = arrow instanceof io.dwg.core.type.DwgHandleRef
                    ? ((io.dwg.core.type.DwgHandleRef) arrow).rawHandle() : 0L;
            l.arrowhead = l.arrowSize > 0.0;
            l.endTangent = direction;
            e.lines.add(l);
        }
        if (bent && direction != null && distance != 0.0) {
            List<double[]> landing = new ArrayList<>();
            landing.add(connection);
            landing.add(end);
            Leader l = leader(landing, 0, color);
            l.lineweight = Lineweights.index(s.value("LINEWEIGHT"));
            e.lines.add(l);
        }
    }

    private static Leader leader(List<double[]> points, int pathType, int color) {
        Leader l = new Leader();
        l.points = points.toArray(new double[0][]);
        l.pathType = pathType;
        l.color = color;
        return l;
    }

    private static int colorIndex(Object o) {
        if (!(o instanceof io.dwg.core.type.CmColor)) {
            return Entity.COLOR_BYBLOCK;
        }
        io.dwg.core.type.CmColor c = (io.dwg.core.type.CmColor) o;
        return (c.getColorType() & 0xFF) == 0xC2 ? Entity.TRUE_COLOR | c.getRgb() & 0xFFFFFF : c.getColorIndex();
    }

    private static double[] coordinates(Object o) {
        if (o instanceof Point3D) {
            Point3D p = (Point3D) o;
            return new double[] { p.x(), p.y(), p.z() };
        }
        if (o instanceof double[]) {
            double[] p = (double[]) o;
            if (p.length >= 2) {
                return new double[] { p[0], p[1], p.length >= 3 ? p[2] : 0.0 };
            }
        }
        return null;
    }

    private static double number(Object o, double fallback) {
        return o instanceof Number ? ((Number) o).doubleValue() : fallback;
    }

    /**
     * REGION, 3DSOLID, BODY: the edges of the ACIS model ({@link AcisEdges}) and the wires AutoCAD
     * stores with it (spec §20.4.41). The stored wires are not the edges: on the samples they are
     * the isolines of the surfaces (a cone saved with ISOLINES 4 stores its 4 generator lines and
     * not its base circle), so both are drawn, as AutoCAD's 2D wireframe shows them.
     */
    private static Wireframe wireframe(io.dwg.entities.AbstractDwgAcisEntity s) {
        Wireframe e = new Wireframe();
        for (io.dwg.entities.AbstractDwgAcisEntity.Wire w : s.wires()) {
            if (w.points().isEmpty()) {
                continue;
            }
            double[][] given = new double[w.points().size()][];
            for (int i = 0; i < given.length; i++) {
                given[i] = xyz(w.points().get(i));
            }
            double[][] points = wirePoints(w.type(), given);
            double[] t = w.transform();
            if (t != null) {
                for (int i = 0; i < points.length; i++) {
                    points[i] = transformed(points[i], t);
                }
            }
            e.wires.add(points);
        }
        e.wires.addAll(modelEdges(s));
        return e.wires.isEmpty() ? null : e;
    }

    /**
     * The points to draw a stored wire by. The spec (§20.4.41) gives the wire type but not its
     * meaning; settled on the samples (1,368 wires, 2026-12-10): type 1 has 2 points, a line;
     * types 2 and 3 have 3 points, type 2 a full circle through them and type 3 the arc from the
     * first through the second to the third. Read so, 70 of the 104 type 2 wires and 326 of the
     * 486 type 3 wires lie on an edge of the ACIS model (as point chains: 0 and 134); the others
     * are isolines across a curved face, such as the meridians and parallels of a sphere.
     */
    static double[][] wirePoints(int type, double[][] p) {
        if ((type != 2 && type != 3) || p.length != 3) {
            return p;
        }
        double[] ab = minus(p[1], p[0]);
        double[] ac = minus(p[2], p[0]);
        double[] n = cross(ab, ac);
        double nn = dot(n, n);
        if (nn == 0) {
            return p;                           // collinear: no circle
        }
        double[] t1 = cross(n, ab);
        double[] t2 = cross(ac, n);
        double[] c = new double[3];
        for (int k = 0; k < 3; k++) {
            c[k] = p[0][k] + (t1[k] * dot(ac, ac) + t2[k] * dot(ab, ab)) / (2 * nn);
        }
        double[] u = minus(p[0], c);
        double r = Math.sqrt(dot(u, u));
        double nl = Math.sqrt(nn);
        double[] e1 = { u[0] / r, u[1] / r, u[2] / r };
        double[] e2 = cross(new double[] { n[0] / nl, n[1] / nl, n[2] / nl }, e1);
        double sweep = 2 * Math.PI;
        if (type == 3) {
            double[] v = minus(p[2], c);
            sweep = Math.atan2(dot(v, e2), dot(v, e1));
            if (sweep <= 0) {
                sweep += 2 * Math.PI;
            }
        }
        int segments = Math.max(2, (int) Math.ceil(sweep / (Math.PI / 36)));
        double[][] out = new double[segments + 1][];
        for (int i = 0; i <= segments; i++) {
            double a = sweep * i / segments;
            double cos = Math.cos(a) * r;
            double sin = Math.sin(a) * r;
            out[i] = new double[] { c[0] + cos * e1[0] + sin * e2[0], c[1] + cos * e1[1] + sin * e2[1],
                    c[2] + cos * e1[2] + sin * e2[2] };
        }
        return out;
    }

    private static double[] minus(double[] a, double[] b) {
        return new double[] { a[0] - b[0], a[1] - b[1], a[2] - b[2] };
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[] { a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0] };
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    /** The edges of the entity's ACIS model; none if the model cannot be read. */
    static List<double[][]> modelEdges(io.dwg.entities.AbstractDwgAcisEntity s) {
        try {
            if (s.sabData() != null) {
                return AcisEdges.of(AcisReader.sab(s.sabData())).polylines();
            }
            if (s.satText() != null) {
                return AcisEdges.of(AcisReader.sat(s.satText())).polylines();
            }
        } catch (RuntimeException e) {
            // AcisReader.FormatException, or a record laid out otherwise than in the samples
        }
        return java.util.Collections.emptyList();
    }

    /**
     * A wire point through the wire's transform: X, Y, Z axes, translation, scale (spec §20.4.41).
     * The spec gives the fields but not how they combine; read as translation + scale × (x·X + y·Y + z·Z).
     * Not yet checked against a file: no wire of the samples has a transform (1,368 wires, 2026-12-10).
     */
    static double[] transformed(double[] p, double[] t) {
        double scale = t[12] == 0.0 ? 1.0 : t[12];
        double[] r = new double[3];
        for (int k = 0; k < 3; k++) {
            r[k] = t[9 + k] + scale * (p[0] * t[k] + p[1] * t[3 + k] + p[2] * t[6 + k]);
        }
        return r;
    }

    private static Text text(DwgText s) {
        Text e = new Text();
        e.elevation = s.elevation();
        e.insertion = xy(s.insertionPoint());
        // The alignment point is used only with a horizontal or vertical alignment. Without one, newer
        // versions do not store it and older versions store zeros, so the insertion point stands in for it.
        boolean aligned = s.horizontalAlignment() != 0 || s.verticalAlignment() != 0;
        e.alignment = !aligned || s.alignmentPoint() == null ? e.insertion.clone() : xy(s.alignmentPoint());
        e.extrusion = io.dwg.entities.Extrusions.share(s.extrusion());
        e.thickness = s.thickness();
        e.oblique = s.obliquAngle();
        e.rotation = s.rotationAngle();
        e.height = s.height();
        e.widthFactor = s.widthFactor();
        e.styleHandle = handle(s.styleHandle());
        e.text = required(s.value());
        e.generation = s.generation();
        e.hAlign = s.horizontalAlignment();
        e.vAlign = s.verticalAlignment();
        return e;
    }

    // the corners carry the elevation as their z
    private static Solid solid(Point3D[] p, double[] extrusion, double thickness) {
        Solid e = new Solid();
        e.thickness = thickness;
        for (int i = 0; i < 4; i++) {
            e.corners[i] = new double[] { p[i].x(), p[i].y() };
        }
        e.elevation = p[0].z();
        e.extrusion = extrusion;
        return e;
    }

    // the high byte of the value says what it is, as in a CMC color (spec §2.11)
    private static int gradientColor(DwgHatch.GradientColor c) {
        int method = c.rgb >>> 24;
        return method == 0xC3 ? c.rgb & 0xFF : method == 0xC2 ? Entity.TRUE_COLOR | c.rgb & 0xFFFFFF : c.index;
    }

    private static Hatch hatch(DwgHatch s) {
        Hatch e = new Hatch();
        e.elevation = s.elevation();
        e.extrusion = required(io.dwg.entities.Extrusions.share(s.extrusion()));
        e.name = s.patternName();
        e.solidFill = s.isSolidFill();
        DwgHatch.Gradient g = s.gradient();
        if (g != null && g.gradientFill != 0 && g.colors.size() > 1) {
            e.gradient = new int[] { gradientColor(g.colors.get(0)), gradientColor(g.colors.get(g.colors.size() - 1)) };
            e.gradientName = g.name == null ? "" : g.name;
            e.gradientAngle = g.angle;
        }
        for (DwgHatch.Loop sl : s.loops()) {
            Hatch.Loop l = new Hatch.Loop();
            l.flag = sl.flags;
            l.polyline = sl.polyline;
            l.closed = sl.closed;
            l.vertices = sl.vertices.toArray(new double[0][]);
            for (DwgHatch.Edge se : sl.edges) {
                Hatch.Edge edge = new Hatch.Edge();
                edge.type = se.type;
                edge.v = se.values;
                edge.ccw = se.counterClockwise;
                edge.degree = se.degree;
                edge.rational = se.rational;
                edge.knots = se.knots;
                edge.controlPoints = se.controlPoints;
                l.edges.add(edge);
            }
            e.loops.add(l);
        }
        for (DwgHatch.PatternLine sp : s.patternLines()) {
            Hatch.PatternLine p = new Hatch.PatternLine();
            p.angle = sp.angle;
            p.x = sp.x;
            p.y = sp.y;
            p.offsetX = sp.offsetX;
            p.offsetY = sp.offsetY;
            p.dashes = sp.dashes;
            e.pattern.add(p);
        }
        return e;
    }

    private static long handle(DwgHandleRef ref) {
        return ref == null ? 0L : ref.rawHandle();
    }

    private static <T> T required(T value) {
        if (value == null) {
            throw new IllegalStateException("value missing");
        }
        return value;
    }

    private static double[] xyz(Point3D p) {
        required(p);
        return new double[] { p.x(), p.y(), p.z() };
    }

    private static double[] xy(Point2D p) {
        required(p);
        return new double[] { p.x(), p.y() };
    }

    private static double[][] points(List<Point3D> list) {
        double[][] result = new double[list.size()][];
        for (int i = 0; i < result.length; i++) {
            result[i] = xyz(list.get(i));
        }
        return result;
    }

    private static double[] doubles(List<Double> list) {
        double[] result = new double[list.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = list.get(i);
        }
        return result;
    }

    /**
     * The TrueType font of a style: the family (1000) and flags (1071) in its extended data of the
     * application ACAD. The samples show bit 0x2000000 with bold fonts and 0x1000000 with italic ones.
     */
    private static void trueType(io.dwg.render.model.TextStyle style, List<io.dwg.entities.XDataRecord> data) {
        boolean acad = false;
        for (io.dwg.entities.XDataRecord r : data) {
            if (r.groupCode() == 1001) {
                acad = "ACAD".equalsIgnoreCase(String.valueOf(r.value()));
            } else if (acad && r.groupCode() == 1000 && r.value() instanceof String) {
                style.fontFamily = (String) r.value();
            } else if (acad && r.groupCode() == 1071 && r.value() instanceof Number) {
                int flags = ((Number) r.value()).intValue();
                style.bold = (flags & 0x2000000) != 0;
                style.italic = (flags & 0x1000000) != 0;
            }
        }
    }
}
