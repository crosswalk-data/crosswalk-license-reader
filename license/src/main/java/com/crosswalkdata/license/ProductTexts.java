/*
 * Copyright (c) 2026 CrossWalk Data. All rights reserved.
 */
package com.crosswalkdata.license;

import java.nio.file.Path;
import java.util.Optional;

/**
 * The product the license messages name, and the tools they send a person to. The defaults are PDI's: the product
 * "PDI", the command {@code ./license.sh} ({@code License.bat} on Windows), activation in Spoon's window, and a PDI
 * that won't start once its license has ended. Naming another product or command drops PDI's Windows command and
 * Spoon, and its license "is no longer licensed" once ended, unless set too. Another product (Helix) names its own, either with the system
 * properties below (for its command line, e.g. {@code helix-license.sh}) or with {@link #set} (for its server).
 *
 * <ul>
 *   <li>{@value #PRODUCT_PROPERTY}: the product, e.g. {@code Helix}</li>
 *   <li>{@value #COMMAND_PROPERTY}: the license command, e.g. {@code helix-license.sh}</li>
 *   <li>{@value #WINDOWS_COMMAND_PROPERTY}: the command on Windows; empty when there is none</li>
 *   <li>{@value #ACTIVATION_WINDOW_PROPERTY}: where a person activates without the command, e.g. {@code
 *       Administration > License in the console}; empty when there is no such place</li>
 *   <li>{@value #AFTER_END_PROPERTY}: what happens when the license has ended, e.g. {@code it is no longer
 *       licensed}</li>
 * </ul>
 */
public final class ProductTexts {

  public static final String PRODUCT_PROPERTY = "crosswalk.license.product.name";
  public static final String COMMAND_PROPERTY = "crosswalk.license.cli.name";
  public static final String WINDOWS_COMMAND_PROPERTY = "crosswalk.license.cli.windowsName";
  public static final String ACTIVATION_WINDOW_PROPERTY = "crosswalk.license.activationWindow";
  public static final String AFTER_END_PROPERTY = "crosswalk.license.afterEnd";

  static final String PDI = "PDI";
  static final String PDI_COMMAND = "./license.sh";
  static final String PDI_WINDOWS_COMMAND = "License.bat";
  static final String PDI_AFTER_END = "it won't start";
  static final String OTHER_AFTER_END = "it is no longer licensed";

  private static volatile String[] set;

  private ProductTexts() {
  }

  /**
   * Names the product and its tools for this process, before system properties and defaults. {@code windowsCommand}
   * and {@code activationWindow} may be null: none.
   */
  public static void set( String product, String command, String windowsCommand, String activationWindow,
                          String afterEnd ) {
    set = new String[] { require( product, "product" ), require( command, "command" ), blankAsEmpty( windowsCommand ),
      blankAsEmpty( activationWindow ), require( afterEnd, "afterEnd" ) };
  }

  /** For tests: back to the system properties and PDI's defaults. */
  static void reset() {
    set = null;
  }

  /** The product, e.g. {@code PDI} or {@code Helix}. */
  public static String product() {
    return value( 0, PRODUCT_PROPERTY, PDI );
  }

  /** The license command, e.g. {@code ./license.sh}. */
  public static String command() {
    return value( 1, COMMAND_PROPERTY, PDI_COMMAND );
  }

  /** The command on Windows: PDI's {@code License.bat}, or none for another product unless it names one. */
  static Optional<String> windowsCommand() {
    return optional( value( 2, WINDOWS_COMMAND_PROPERTY, isPdi() ? PDI_WINDOWS_COMMAND : "" ) );
  }

  /** Where a person activates without the command; empty for PDI's Spoon, which has its own wording. */
  static Optional<String> activationWindow() {
    return optional( value( 3, ACTIVATION_WINDOW_PROPERTY, "" ) );
  }

  /** What happens once the license has ended: PDI won't start; another product is no longer licensed. */
  static String afterEnd() {
    return value( 4, AFTER_END_PROPERTY, isPdi() ? PDI_AFTER_END : OTHER_AFTER_END );
  }

  /** Whether the messages are PDI's own (Spoon's activation window, the PDI folder). */
  static boolean isPdi() {
    return set == null && blank( System.getProperty( PRODUCT_PROPERTY ) ) && blank( System.getProperty(
      COMMAND_PROPERTY ) ) && blank( System.getProperty( ACTIVATION_WINDOW_PROPERTY ) );
  }

  /** {@code './license.sh activate'}. */
  public static String run( String args ) {
    return "'" + command() + " " + args + "'";
  }

  /** {@code ' (License.bat activate on Windows)'}, or nothing without a Windows command. */
  static String onWindows( String args ) {
    return windowsCommand().map( w -> " (" + w + " " + args + " on Windows)" ).orElse( "" );
  }

  /** Where a dropped activation file goes: beside a configured license file, else the PDI folder. */
  static String dropFolder() {
    if ( LicenseStore.isFileConfigured() ) {
      Path dir = LicenseStore.getLicenseFilePath().toAbsolutePath().getParent();
      return "the license file's folder (" + dir + ")";
    }
    return "the " + product() + " folder";
  }

  private static String value( int index, String property, String fallback ) {
    String[] given = set;
    if ( given != null ) {
      return given[ index ];
    }
    String v = System.getProperty( property );
    return v == null ? fallback : v.trim();
  }

  private static Optional<String> optional( String v ) {
    return v == null || v.isEmpty() ? Optional.empty() : Optional.of( v );
  }

  private static String require( String v, String what ) {
    if ( blank( v ) ) {
      throw new IllegalArgumentException( what + " is needed" );
    }
    return v.trim();
  }

  private static String blankAsEmpty( String v ) {
    return v == null ? "" : v.trim();
  }

  private static boolean blank( String v ) {
    return v == null || v.trim().isEmpty();
  }
}
