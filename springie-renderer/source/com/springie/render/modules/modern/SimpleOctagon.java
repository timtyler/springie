// This code has been placed into the public domain by its author

package com.springie.render.modules.modern;

/**
 * A flat, viewer-facing octagon for node rendering. All eight corners
 * sit on the unit circle in the z = 0 plane, wound counter-clockwise
 * like SimpleHexagon, so the backface test keeps it: nodes render as
 * billboard octagons. The first corner is at 22.5 degrees, giving flat
 * top, bottom and sides (a stop-sign orientation).
 */
public class SimpleOctagon extends ObjectBase {
  public SimpleOctagon() {
    final Double3D[] po = new Double3D[8];
    final int[] face = new int[8];
    for (int i = 0; i < po.length; i++) {
      final double angle = Math.PI / 8 + i * Math.PI / 4;
      po[i] = new Double3D(Math.cos(angle), Math.sin(angle), 0);
      face[i] = i;
    }
    this.points = po;
    this.faces = new int[][] {face};
  }
}
