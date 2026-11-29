package io.dwg.sections.objects;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.dwg.core.type.DwgHandleRef;
import io.dwg.entities.AbstractDwgPolyline;
import io.dwg.entities.DwgObject;
import io.dwg.entities.concrete.DwgBlockHeader;
import io.dwg.entities.concrete.DwgInsert;

/**
 * The order of entities in R13–R2000 files (stage 1 of doc/records/design-version-neutral-model.md):
 * a block header, a polyline and an INSERT give their first and last entity, and each entity its
 * previous and next one (§20.4.2; with Nolinks set the handle before and after its own). This
 * turns the chains into the ordered lists the model has for every version
 * ({@link DwgBlockHeader#ownedEntityHandles()}, {@link AbstractDwgPolyline#vertexHandles()},
 * {@link DwgInsert#attribHandles()}), and back into links for writing.
 *
 * <p>Checked on the R13–R2000 samples: every chain starts with a previous of 0 and ends with a
 * next of 0 at the last entity (298 blocks); the blocks' chains hold exactly their entities, model
 * space those with entity mode 2, the layouts' paper spaces their viewports. In one file the
 * active paper space has no chain while two viewports have entity mode 1: they are in no list.
 */
public final class EntityChains {

    private EntityChains() {
    }

    /** Fills the lists from the links ({@code links}: handle → previous, next; -1 for Nolinks). */
    public static void toLists(Map<Long, DwgObject> objects, Map<Long, long[]> links) {
        for (DwgObject o : objects.values()) {
            if (o instanceof DwgBlockHeader) {
                DwgBlockHeader b = (DwgBlockHeader) o;
                if (b.ownedEntityHandles().isEmpty()) {
                    walk(links, b.firstEntityHandle(), b.lastEntityHandle()).forEach(h -> b.addOwnedEntityHandle(DwgHandleRef.of(h)));
                }
            } else if (o instanceof AbstractDwgPolyline) {
                AbstractDwgPolyline p = (AbstractDwgPolyline) o;
                if (p.vertexHandles().isEmpty()) {
                    walk(links, p.firstVertexHandle(), p.lastVertexHandle()).forEach(h -> p.addVertexHandle(DwgHandleRef.of(h)));
                }
            } else if (o instanceof DwgInsert) {
                DwgInsert i = (DwgInsert) o;
                if (i.hasAttribs() && i.attribHandles().isEmpty()) {
                    walk(links, i.firstAttribHandle(), i.lastAttribHandle()).forEach(h -> i.addAttribHandle(DwgHandleRef.of(h)));
                }
            }
        }
    }

    /** The handles from {@code first} to {@code last} along the next links; empty when the chain breaks. */
    static List<Long> walk(Map<Long, long[]> links, DwgHandleRef firstRef, DwgHandleRef lastRef) {
        List<Long> chain = new ArrayList<>();
        long first = firstRef == null ? 0 : firstRef.rawHandle();
        long last = lastRef == null ? 0 : lastRef.rawHandle();
        if (first == 0) {
            return chain;
        }
        Set<Long> seen = new HashSet<>();
        for (long h = first; ; ) {
            long[] link = links.get(h);
            if (link == null || !seen.add(h)) {
                return new ArrayList<>();
            }
            chain.add(h);
            if (h == last) {
                return chain;
            }
            h = link[1] < 0 ? h + 1 : link[1];
        }
    }

    /**
     * The links to write: for each entity in a list its previous and next in that list (0 at the
     * ends), for the others 0 and 0.
     */
    public static Map<Long, long[]> toLinks(Iterable<DwgObject> objects) {
        return toLinks(objects, java.util.Collections.emptySet());
    }

    /** {@link #toLinks(Iterable)} for the entities not in {@code leftOut}. */
    public static Map<Long, long[]> toLinks(Iterable<DwgObject> objects, Set<Long> leftOut) {
        Map<Long, long[]> links = new HashMap<>();
        for (DwgObject o : objects) {
            List<DwgHandleRef> list = null;
            if (o instanceof DwgBlockHeader) {
                list = ((DwgBlockHeader) o).ownedEntityHandles();
            } else if (o instanceof AbstractDwgPolyline) {
                list = ((AbstractDwgPolyline) o).vertexHandles();
            } else if (o instanceof DwgInsert) {
                list = ((DwgInsert) o).attribHandles();
            }
            if (list == null) {
                continue;
            }
            if (!leftOut.isEmpty()) {
                List<DwgHandleRef> kept = new ArrayList<>();
                for (DwgHandleRef h : list) {
                    if (!leftOut.contains(h.rawHandle())) {
                        kept.add(h);
                    }
                }
                list = kept;
            }
            for (int i = 0; i < list.size(); i++) {
                long previous = i == 0 ? 0 : list.get(i - 1).rawHandle();
                long next = i == list.size() - 1 ? 0 : list.get(i + 1).rawHandle();
                links.put(list.get(i).rawHandle(), new long[] {previous, next});
            }
        }
        return links;
    }
}
