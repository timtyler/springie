// This code has been placed into the public domain by its author.

/**
 * Springie command: the message bus (DemoRegistry) through which
 * the GUI, the demos and the modification operations talk to the
 * engine. Demo providers are discovered via ServiceLoader.
 */
module com.springie.command {
  requires com.springie.base;
  requires com.springie.edit;
  requires com.springie.engine;
  requires com.springie.io;
  requires com.springie.presets;

  uses com.springie.messages.DemoProvider;

  exports com.springie.messages;
  exports com.springie.messages.commands;
}
