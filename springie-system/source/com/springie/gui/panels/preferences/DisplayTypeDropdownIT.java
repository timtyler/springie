// This program has been placed into the public domain by its author.

package com.springie.gui.panels.preferences;

import com.springie.gui.GuiTestSupport;
import com.springie.render.RendererDelegator;
import com.springie.render.modules.modern.ModularRendererNew;
import com.springie.render.modules.original.ModularRendererOld;
import com.springie.render.modules.raytraced.ModularRendererRaytraced;
import java.awt.Choice;
import java.awt.Component;
import java.awt.Label;
import java.awt.Panel;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Renderer: dropdown (the renderer options) lives under the
 * Renderer tab now, not at the top of the Display panel. It appears twice:
 * once at the top of the shared Renderer tab (polygon and ray-traced
 * renderers) and once in the original renderer's own Renderer tab, so that
 * picking the Original renderer never strands the user with no way back.
 * The two copies stay in sync.
 *
 * <p>Selections are driven by dispatching a synthetic ItemEvent to the
 * AWT Choice's listeners, which exercises the real listener path
 * (Choice.select() alone fires no event).
 */
class DisplayTypeDropdownIT {

  @BeforeAll
  static void boot() throws Exception {
    GuiTestSupport.bootApp();
  }

  /** Pin the Polygon renderer before each test; also restores the state. */
  @BeforeEach
  void pinPolygonRenderer() throws Exception {
    selectRenderer(sharedDropdown(), "Polygon");
  }

  /** The Renderer: row: a "Renderer:" label plus the dropdown. */
  private static Choice displayTypeChoice(final Panel holder) throws Exception {
    final Choice[] found = new Choice[1];
    SwingUtilities.invokeAndWait(() -> {
      for (int i = 0; i < holder.getComponentCount() && found[0] == null; i++) {
        found[0] = findChoice(holder.getComponent(i));
      }
    });
    return found[0];
  }

  private static Choice findChoice(final Component component) {
    if (component instanceof Choice) {
      return (Choice) component;
    }
    if (component instanceof Panel) {
      final Panel panel = (Panel) component;
      for (int i = 0; i < panel.getComponentCount(); i++) {
        final Choice choice = findChoice(panel.getComponent(i));
        if (choice != null) {
          return choice;
        }
      }
    }
    return null;
  }

  private static Choice sharedDropdown() throws Exception {
    return displayTypeChoice(PreferencesPanels.panel_preferences_shared_show.panel_main);
  }

  private static Choice originalTabDropdown() throws Exception {
    return displayTypeChoice(
        PreferencesPanels.panel_preferences_renderer_original.panel_renderer_tab);
  }

  private static boolean hasDisplayTypeLabel(final Panel holder) throws Exception {
    final boolean[] found = new boolean[1];
    SwingUtilities.invokeAndWait(() -> {
      found[0] = findLabel(holder, "Renderer:");
    });
    return found[0];
  }

  private static boolean findLabel(final Component component, final String text) {
    if (component instanceof Label) {
      return text.equals(((Label) component).getText());
    }
    if (component instanceof Panel) {
      final Panel panel = (Panel) component;
      for (int i = 0; i < panel.getComponentCount(); i++) {
        if (findLabel(panel.getComponent(i), text)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Drives the real item listener the way a user picking from the
   * dropdown would.
   */
  private static void selectRenderer(final Choice dropdown, final String namePart)
      throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      String target = null;
      for (int i = 0; i < dropdown.getItemCount(); i++) {
        if (dropdown.getItem(i).contains(namePart)) {
          target = dropdown.getItem(i);
        }
      }
      assertNotNull(target, "no renderer option containing '" + namePart + "'");
      final ItemEvent event = new ItemEvent(dropdown,
          ItemEvent.ITEM_STATE_CHANGED, target, ItemEvent.SELECTED);
      for (final ItemListener listener : dropdown.getItemListeners()) {
        listener.itemStateChanged(event);
      }
    });
  }

  private static String selectedItem(final Choice dropdown) throws Exception {
    final String[] selected = new String[1];
    SwingUtilities.invokeAndWait(() -> {
      selected[0] = dropdown.getSelectedItem();
    });
    return selected[0];
  }

  @Test
  void rendererTabStartsWithDisplayType() throws Exception {
    final Panel shared = PreferencesPanels.panel_preferences_shared_show.panel_main;
    final Choice dropdown = sharedDropdown();
    assertNotNull(dropdown, "the Main sub-tab must hold a dropdown");
    assertTrue(hasDisplayTypeLabel(shared),
        "the Main sub-tab must label it 'Renderer:'");
    assertEquals(4, dropdown.getItemCount(),
        "the dropdown must offer the four renderers");

    // It must be the first row of the tab, not buried below the options.
    final Component[] first = new Component[1];
    SwingUtilities.invokeAndWait(() -> {
      first[0] = shared.getComponent(0);
    });
    assertTrue(first[0] instanceof Panel
        && findChoice(first[0]) == dropdown,
        "the Renderer: row must sit at the top of the Renderer tab");
  }

  /** Index of the "Rays per frame:" row in the Main sub-tab, or -1. */
  private static int raysRowIndex() throws Exception {
    final Panel shared = PreferencesPanels.panel_preferences_shared_show.panel_main;
    final int[] index = { -1 };
    SwingUtilities.invokeAndWait(() -> {
      for (int i = 0; i < shared.getComponentCount(); i++) {
        if (findLabel(shared.getComponent(i), "Rays per frame:")) {
          index[0] = i;
        }
      }
    });
    return index[0];
  }

  @Test
  void raysRowOnlyUnderRendererDropdownWhileRaytracing() throws Exception {
    // Default Polygon (pinned in setUp): no rays row.
    assertEquals(-1, raysRowIndex(),
        "the rays row must be hidden for the Polygon renderer");

    // Both ray-traced modes show it, directly under the Renderer: row.
    final Choice shared = sharedDropdown();
    selectRenderer(shared, "Ray-traced (quality)");
    assertEquals(1, raysRowIndex(),
        "the rays row must sit directly under the Renderer: dropdown");
    selectRenderer(shared, "Ray-traced (fast)");
    assertEquals(1, raysRowIndex(),
        "the rays row must stay under the Renderer: dropdown in fast mode");

    // Original hides it again, and it never appears in that tab.
    selectRenderer(shared, "Original");
    assertEquals(-1, raysRowIndex(),
        "the rays row must be hidden for the Original renderer");
    final boolean[] in_original = new boolean[1];
    SwingUtilities.invokeAndWait(() -> {
      in_original[0] = findLabel(
          PreferencesPanels.panel_preferences_renderer_original
              .panel_renderer_tab, "Rays per frame:");
    });
    assertTrue(!in_original[0],
        "the rays row must not appear in the original renderer's tab");

    // Reset preferences returns to Polygon and hides the row.
    selectRenderer(shared, "Ray-traced (quality)");
    assertEquals(1, raysRowIndex());
    SwingUtilities.invokeAndWait(() ->
        PreferencesPanels.panel_preferences_display.resetToDefaults());
    assertEquals(-1, raysRowIndex(),
        "Reset preferences must hide the rays row");
  }

  @Test
  void originalRendererTabHasItsOwnDropdown() throws Exception {
    final Choice dropdown = originalTabDropdown();
    assertNotNull(dropdown,
        "the original renderer's Renderer tab must hold a dropdown");
    assertEquals(4, dropdown.getItemCount(),
        "the original tab's dropdown must offer the four renderers");
  }

  @Test
  void dropdownOffersNoSparseRenderer() throws Exception {
    final Choice dropdown = sharedDropdown();
    for (int i = 0; i < dropdown.getItemCount(); i++) {
      assertTrue(!dropdown.getItem(i).toLowerCase().contains("sparse"),
          "no renderer option may be a sparse renderer: "
              + dropdown.getItem(i));
    }
  }

  @Test
  void speckleIsIndependentOfRendererChoice() throws Exception {
    final Choice shared = sharedDropdown();
    final int saved = RendererDelegator.speckle;
    try {
      // Picking a ray-traced renderer leaves the speckle setting
      // alone: it is an option on the renderers now, not a renderer.
      selectRenderer(shared, "Ray-traced (quality)");
      SwingUtilities.invokeAndWait(() -> {
        assertTrue(RendererDelegator.renderer instanceof ModularRendererRaytraced,
            "picking quality must swap in the ray-traced renderer");
        assertEquals(RendererDelegator.SPECKLE_SOLID, RendererDelegator.speckle,
            "picking quality must not change the speckle setting");
      });

      // And switching renderers does not reset a speckle choice.
      RendererDelegator.speckle = RendererDelegator.SPECKLE_SPARSE;
      selectRenderer(shared, "Ray-traced (fast)");
      SwingUtilities.invokeAndWait(() -> {
        assertTrue(RendererDelegator.renderer instanceof ModularRendererRaytraced,
            "picking fast must keep the ray-traced renderer");
        assertEquals(RendererDelegator.SPECKLE_SPARSE, RendererDelegator.speckle,
            "switching to fast must keep the speckle setting");
      });
      selectRenderer(shared, "Polygon");
      assertEquals(RendererDelegator.SPECKLE_SPARSE, RendererDelegator.speckle,
          "leaving the ray-traced renderers must keep the speckle setting");
    } finally {
      RendererDelegator.speckle = saved;
    }
  }

  @Test
  void switchingAwayAndBackNeverStrandsTheUser() throws Exception {
    final Choice shared = sharedDropdown();

    // Pick the Original renderer from the shared tab's dropdown.
    selectRenderer(shared, "Original");
    SwingUtilities.invokeAndWait(() -> {
      assertTrue(RendererDelegator.renderer instanceof ModularRendererOld,
          "picking Original must swap in the original renderer");
      assertSame(PreferencesPanels.panel_preferences_renderer_original.panel,
          PreferencesPanels.panel_preferences_display.panel_main.getComponent(0),
          "the Display panel must show the original renderer's tabs");
    });

    // The original tab's own dropdown stayed in sync and still works.
    final Choice originalTab = originalTabDropdown();
    assertEquals(selectedItem(shared), selectedItem(originalTab),
        "the two dropdowns must stay in sync");

    // Switch back from inside the original renderer's tab bar.
    selectRenderer(originalTab, "Polygon");
    SwingUtilities.invokeAndWait(() -> {
      assertTrue(RendererDelegator.renderer instanceof ModularRendererNew,
          "picking Polygon must swap the polygon renderer back in");
      assertSame(PreferencesPanels.panel_preferences_renderer_modern.panel,
          PreferencesPanels.panel_preferences_display.panel_main.getComponent(0),
          "the Display panel must show the polygon renderer's tabs again");
    });
    assertEquals(selectedItem(originalTab), selectedItem(shared),
        "the shared dropdown must follow the switch back");
  }
}
