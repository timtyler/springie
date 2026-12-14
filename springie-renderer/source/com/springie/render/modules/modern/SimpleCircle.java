// This code has been placed into the public domain by its author

package com.springie.render.modules.modern;

/**
 * A flat, viewer-facing circle for node rendering: a regular polygon
 * with enough sides to look round at node sizes. All corners sit on
 * the unit circle in the z = 0 plane, wound counter-clockwise like
 * SimpleHexagon: nodes render as billboard discs. Always visible --
 * it skips the backface test, whose first-three-points check flipped
 * sign under integer rounding at small radii and made discs flicker
 * out (Tim, 2026-12-13).
 */
public class SimpleCircle extends ObjectBase {
  /** Sides in the polygon approximating the circle; tune for smoothness. */
  static final int SIDES = 32;

  public SimpleCircle() {
    final Double3D[] po = new Double3D[SIDES];
    final int[] face = new int[SIDES];
    for (int i = 0; i < SIDES; i++) {
      final double angle = Math.PI / 2 + i * 2 * Math.PI / SIDES;
      po[i] = new Double3D(Math.cos(angle), Math.sin(angle), 0);
      face[i] = i;
    }
    this.points = po;
    this.faces = new int[][] {face};
    this.always_visible = true;
  }
}
