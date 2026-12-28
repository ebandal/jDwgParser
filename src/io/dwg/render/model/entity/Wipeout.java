package io.dwg.render.model.entity;

/** WIPEOUT: its outline, as in {@link Wireframe}, and the area inside, which hides what is drawn before it. */
public class Wipeout extends Wireframe {
    /** Whether it hides anything; false when its image is switched off. */
    public boolean masks = true;
    public boolean frame = true;
}
