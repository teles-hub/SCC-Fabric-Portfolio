package de.scc.calculator.network;

/** A monitor that can toggle between a flat 2D item display and a 3D block display. */
public interface MonitorLook {
    boolean display3d();

    void setDisplay3d(boolean display3d);
}
