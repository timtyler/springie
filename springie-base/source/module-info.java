// This code has been placed into the public domain by its author.

/**
 * Springie base: constants, geometry, general utilities and the
 * bundled FDL/XML support code. No dependencies on other Springie
 * modules.
 *
 * <p>Only the packages other modules genuinely use are exported;
 * com.tifsoft.fdl.old and the uk.org.fdl reader/tokeniser packages
 * are used inside this module only and stay encapsulated.
 */
module com.springie.base {
  requires java.desktop;
  requires java.xml;
  requires org.slf4j;

  exports com.springie.constants;
  exports com.springie.geometry;
  exports com.springie.utilities;
  exports com.springie.utilities.general;
  exports com.springie.utilities.math;
  exports com.springie.utilities.random;
  exports com.tifsoft.utilities.execute;
  exports com.tifsoft.xml.driver;
  exports com.tifsoft.xml.writer;
  exports uk.org.fdl.object;
  exports uk.org.fdl.writer;
}
