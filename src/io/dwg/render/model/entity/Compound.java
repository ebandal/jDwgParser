package io.dwg.render.model.entity;

import java.util.ArrayList;
import java.util.List;

/** An entity drawn as parts with their own colors (MLINE, stored graphics); a BYBLOCK part has the entity's color. */
public class Compound extends Entity {
    public List<Entity> parts = new ArrayList<>();
}
