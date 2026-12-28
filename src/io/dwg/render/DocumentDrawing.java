package io.dwg.render;

import java.util.ArrayList;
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
import io.dwg.render.model.entity.Arc;
import io.dwg.render.model.entity.Circle;
import io.dwg.render.model.entity.Dimension;
import io.dwg.render.model.entity.Ellipse;
import io.dwg.render.model.entity.Entity;
import io.dwg.render.model.entity.Face3d;
import io.dwg.render.model.entity.Hatch;
import io.dwg.render.model.entity.Insert;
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
import io.dwg.render.model.entity.Solid;
import io.dwg.render.model.entity.Spline;
import io.dwg.render.model.entity.Text;
import io.dwg.render.model.entity.Wireframe;
import io.dwg.acis.AcisEdges;
import io.dwg.acis.AcisReader;

/**
 * Builds what the {@link Renderer} draws from a {@link DwgDocument} : layers, blocks and the entities of the
 * model space and of each block.
 *
 * Entities of a type the renderer does not draw are left out. An entity of a drawable type whose data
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
        private boolean keepObjects = true;

        /**
         * Whether each entity keeps its object header ({@code Entity.object}: handle, type name),
         * which the comparison tools use and drawing does not. Default true.
         */
        public Builder keepObjects(boolean keep) {
            this.keepObjects = keep;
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
                Entity e;
                try {
                    e = entity(a);
                } catch (RuntimeException ex) {
                    // a drawable type whose data is missing or unusable
                    d.failedCount++;
                    return;
                }
                if (e == null) {
                    return;
                }
                common(e, a, keepObjects);
                d.decodedCount++;
                entities.add(e);
                if (e instanceof Insert || e instanceof PolyfaceMesh || e instanceof Polyline) {
                    parents.put(o.handle(), e);
                }
            }
        }

        /** The drawing of the objects given so far. */
        public Drawing build() {
            // Sub-entities belong to the entity that precedes them : attributes to their block reference,
            // vertices to their polyline. When the owner handle names that entity, it is used instead.
            Entity parent = null;
            for (Entity e : entities) {
                boolean attrib = e instanceof Text && ((Text) e).attribute;
                if (attrib || e instanceof PolyfaceVertex || e instanceof PolylineVertex) {
                    Entity owner = e.entMode == Entity.MODE_OWNED ? parents.get(e.ownerHandle) : null;
                    if (!(owner instanceof Insert) && !(owner instanceof PolyfaceMesh) && !(owner instanceof Polyline)) {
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
                    } else if (e instanceof PolylineVertex && owner instanceof Polyline) {
                        PolylineVertex v = (PolylineVertex) e;
                        // spline frame control points are not on the drawn curve
                        if ((v.flags & PolylineVertex.FLAG_SPLINE_FRAME) == 0) {
                            ((Polyline) owner).points.add(v.point);
                            ((Polyline) owner).bulges.add(v.bulge);
                        }
                    }
                    continue;
                }
                if (e instanceof Insert || e instanceof PolyfaceMesh || e instanceof Polyline) {
                    parent = e;
                }
                if (e.entMode == Entity.MODE_MODEL_SPACE) {
                    d.modelSpace.add(e);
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
        l.color = o.color() == null ? Entity.COLOR_BYLAYER : o.color().getColorIndex();
        l.frozen = o.isFrozen();
        l.off = !o.isOn();
        return l;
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
        e.entMode = a.entityMode();
        e.color = a.color() == null ? Entity.COLOR_BYLAYER : a.color().getColorIndex();
        e.ltypeScale = a.lineTypeScale();
        e.invisible = (a.invisibility() & 1) != 0;
        e.lineweight = (int) a.lineWeight();
        e.ownerHandle = handle(a.ownerHandle());
        e.layerHandle = handle(a.layerHandle());
    }

    /** @return the entity for the renderer, or null if the renderer does not draw this type */
    private static Entity entity(AbstractDwgEntity o) {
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
            DwgLwPolyline s = (DwgLwPolyline) o;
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
            e.height = s.height();
            e.attachment = s.attachmentPoint();
            e.text = required(s.text());
            return e;
        }
        if (o instanceof DwgPoint) {
            Point e = new Point();
            e.position = xyz(((DwgPoint) o).position());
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
            return solid(((DwgSolid) o).points(), io.dwg.entities.Extrusions.share(((DwgSolid) o).extrusion()));
        }
        if (o instanceof DwgTrace) {
            return solid(((DwgTrace) o).points(), io.dwg.entities.Extrusions.share(((DwgTrace) o).extrusion()));
        }
        if (o instanceof DwgLeader) {
            DwgLeader s = (DwgLeader) o;
            Leader e = new Leader();
            e.pathType = s.pathType();
            e.points = points(s.points());
            e.arrowhead = s.isArrowheadOn();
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
        if (o instanceof DwgInsert && !(o instanceof io.dwg.entities.concrete.DwgTable)) {
            // ACAD_TABLE (an INSERT of its "*T" block) is not drawn yet
            return insert((DwgInsert) o);
        }
        if (o instanceof DwgMLeader) {
            return mleader((DwgMLeader) o);
        }
        if (o instanceof DwgDimension) {
            Dimension e = new Dimension();
            e.blockHandle = handle(((DwgDimension) o).blockHandle());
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
        if (o instanceof io.dwg.entities.AbstractDwgAcisEntity) {
            return wireframe((io.dwg.entities.AbstractDwgAcisEntity) o);
        }
        return null;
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
                if (rot != 0.0) {
                    t.xAxis = new double[] { Math.cos(rot), Math.sin(rot), 0.0 };
                } else if (dir != null && (dir[0] != 0.0 || dir[1] != 0.0)) {
                    t.xAxis = dir;
                } else {
                    t.xAxis = new double[] { 1.0, 0.0, 0.0 };
                }
                t.height = h;
                t.rectWidth = number(c.get("WIDTH"), 0.0);
                int align = (int) number(c.get("TEXTALIGN"), 0.0);
                t.attachment = 1 + (align == 1 ? 1 : align == 2 ? 2 : 0);
                t.text = text;
                e.text = t;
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

    /**
     * The lines of one leader root. POINTS holds the arrow end and the bends; the other end is the
     * root's connection point. From there the landing (dogleg) goes to the content.
     */
    private static void leaderLines(MLeader e, DwgMLeader s, Map<String, Object> root) {
        Object lines = root.get("LINES");
        double[] connection = coordinates(root.get("CONNECTION"));
        if (!(lines instanceof List) || connection == null) {
            return;
        }
        int type = (int) number(s.value("LEADERTYPE"), 1.0);
        int color = colorIndex(s.value("LEADERCOLOR"));
        boolean drawn = false;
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
            points.add(connection);
            e.lines.add(leader(points, lineType == 2 ? 1 : 0,
                    (overrides & LINE_OVERRIDES_COLOR) != 0 ? colorIndex(line.get("COLOR")) : color));
            drawn = true;
        }
        double[] direction = coordinates(root.get("DIRECTION"));
        double distance = number(root.get("LANDINGDISTANCE"), 0.0);
        if (drawn && Boolean.TRUE.equals(s.value("DOGLEG")) && direction != null && distance != 0.0) {
            List<double[]> landing = new ArrayList<>();
            landing.add(connection);
            landing.add(new double[] { connection[0] + direction[0] * distance,
                    connection[1] + direction[1] * distance, connection[2] + direction[2] * distance });
            e.lines.add(leader(landing, 0, color));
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
        return o instanceof io.dwg.core.type.CmColor ? ((io.dwg.core.type.CmColor) o).getColorIndex() : Entity.COLOR_BYBLOCK;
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
        e.text = required(s.value());
        e.generation = s.generation();
        e.hAlign = s.horizontalAlignment();
        e.vAlign = s.verticalAlignment();
        return e;
    }

    // the corners carry the elevation as their z
    private static Solid solid(Point3D[] p, double[] extrusion) {
        Solid e = new Solid();
        for (int i = 0; i < 4; i++) {
            e.corners[i] = new double[] { p[i].x(), p[i].y() };
        }
        e.elevation = p[0].z();
        e.extrusion = extrusion;
        return e;
    }

    private static Hatch hatch(DwgHatch s) {
        Hatch e = new Hatch();
        e.elevation = s.elevation();
        e.extrusion = required(io.dwg.entities.Extrusions.share(s.extrusion()));
        e.name = s.patternName();
        e.solidFill = s.isSolidFill();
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
}
