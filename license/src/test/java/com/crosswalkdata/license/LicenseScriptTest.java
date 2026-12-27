/*! ******************************************************************************
 *
 * Pentaho Data Integration
 *
 * Copyright (C) 2026 by Hitachi Vantara : http://www.pentaho.com
 *
 *******************************************************************************
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 ******************************************************************************/

package com.crosswalkdata.license;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Freezes {@code license.sh}, the command servers without a desktop use: its commands, exit codes (0 done, 1 refused,
 * 2 wrong usage) and the lines scripts read. It runs the real script from the assembly, with the module's own classes
 * packed as {@code lib/kettle-license-*.jar} in a throw-away PDI folder.
 * <p>
 * TEST ONLY: that jar trusts the golden test key instead of PDI's built-in key, so the golden licenses
 * ({@code golden/README.md}) are genuine to it. Only licenses that end in 2099 are used, because the script checks at
 * the real time. Needs {@code sh}; skipped on Windows.
 */
public class LicenseScriptTest {

  private static final String KEY_RESOURCE = LicenseVerifier.PUBLIC_KEY_RESOURCE.substring( 1 );

  private Path pdi;
  private Path home;

  @Before
  public void makePdiFolder() throws Exception {
    Assume.assumeFalse( "needs sh", System.getProperty( "os.name" ).toLowerCase().startsWith( "windows" ) );
    Path script = assemblyFile( "license.sh" );
    Assume.assumeTrue( "license.sh not found next to this module", script != null );
    pdi = Files.createTempDirectory( "license-script-test" );
    home = Files.createDirectories( pdi.resolve( "home" ) );
    Files.write( pdi.resolve( "license.sh" ), adopted( Files.readAllBytes( script ) ) );
    Files.copy( assemblyFile( "set-pentaho-env.sh" ), pdi.resolve( "set-pentaho-env.sh" ) );
    Files.createDirectories( pdi.resolve( "lib" ) );
    testOnlyJar( pdi.resolve( "lib/crosswalk-license-TEST-ONLY.jar" ) );
    // not in the PDI folder itself: activation files there are installed at the next check (see below)
    Files.createDirectories( pdi.resolve( "codes" ) );
    for ( String name : new String[] { "v1-unbound.helixact", "v1-bound.helixact", "v1-key.txt",
      "v1-bad-signature-bound.helixact", "v2-unbound.helixact" } ) {
      Files.write( pdi.resolve( "codes" ).resolve( name ), GoldenLicenses.bytes( name ) );
    }
  }

  @After
  public void removePdiFolder() throws IOException {
    if ( pdi != null ) {
      try ( Stream<Path> files = Files.walk( pdi ) ) {
        files.sorted( Comparator.reverseOrder() ).map( Path::toFile ).forEach( File::delete );
      }
    }
  }

  @Test
  public void usageMistakesExitWith2() throws Exception {
    Run none = run();
    assertEquals( 2, none.exit );
    assertTrue( none.out, none.out.startsWith( "usage: license <activate | status | deactivate | usage>" ) );
    assertEquals( 2, run( "no-such-command" ).exit );
    Run install = run( "install" );
    assertEquals( 2, install.exit );
    assertEquals( "usage: license install <activation code | file>", install.err.trim() );
    Run request = run( "request" );
    assertEquals( 2, request.exit );
    assertEquals( "usage: license request <license key | file> [--out <file>]", request.err.trim() );
  }

  @Test
  public void installStatusDeactivate() throws Exception {
    Run status = run( "status" );
    assertEquals( 1, status.exit );
    assertTrue( status.out, status.out.startsWith( "Not licensed: No license is installed (" ) );
    assertTrue( status.out, status.out.contains( "License file: " + licenseFile() ) );

    Run install = run( "install", "codes/v1-unbound.helixact" );
    assertEquals( install.err, 0, install.exit );
    assertTrue( install.out, install.out.startsWith( "License installed: customer=TEST-ONLY Golden Customer,"
      + " edition=ee, expires=2099-01-01 (in " ) );
    assertTrue( install.out, install.out.trim().endsWith(
      "license id=7e570000-0000-4000-8000-000000000001, unbound activation" ) );
    assertEquals( GoldenLicenses.text( "v1-unbound.helixact" ).trim(),
      new String( Files.readAllBytes( licenseFile() ), StandardCharsets.US_ASCII ) );

    status = run( "status" );
    assertEquals( 0, status.exit );
    assertTrue( status.out, status.out.startsWith( "Licensed: customer=TEST-ONLY Golden Customer, edition=ee," ) );

    Run deactivate = run( "deactivate" );
    assertEquals( deactivate.err, 0, deactivate.exit );
    assertTrue( deactivate.out, deactivate.out.startsWith( "License deactivated on this machine. Release code:" ) );
    String code = Arrays.stream( deactivate.out.split( "\n" ) ).filter( l -> l.startsWith( ReleaseCode.PREFIX ) )
      .findFirst().orElseThrow( () -> new AssertionError( deactivate.out ) );
    ReleaseCode release = ReleaseCode.decode( code );
    assertEquals( GoldenLicenses.id( 1 ), release.getLicenseId() );
    assertEquals( GoldenLicenses.id( 102 ), release.getActivationId() );
    assertFalse( Files.exists( licenseFile() ) );

    Run again = run( "deactivate" );
    assertEquals( 1, again.exit );
    assertEquals( "No activation is installed in " + licenseFile() + ".", again.err.trim() );
    assertEquals( 1, run( "status" ).exit );
  }

  @Test
  public void installRefusesWhatIsNotAValidActivationForThisMachine() throws Exception {
    Run bound = run( "install", "codes/v1-bound.helixact" );   // bound to the made-up golden machine
    assertEquals( 1, bound.exit );
    assertTrue( bound.err, bound.err.startsWith( "Not installing: This license was activated for another machine" ) );

    Run key = run( "install", "codes/v1-key.txt" );
    assertEquals( 1, key.exit );
    assertEquals( "error: That is a license key (HELIX1-), not an activation code. Activation codes start with"
      + " HELIXACT-.", key.err.trim() );

    Run tampered = run( "install", "codes/v1-bad-signature-bound.helixact" );
    assertEquals( 1, tampered.exit );
    assertTrue( tampered.err, tampered.err.startsWith( "Not installing: License signature does not match" ) );
    assertFalse( Files.exists( licenseFile() ) );
  }

  /** Servers without a desktop: an activation file dropped into the Kettle folder is installed at the next check. */
  @Test
  public void droppedActivationFileIsInstalled() throws Exception {
    Path kettle = Files.createDirectories( home.resolve( ".kettle" ) );
    Files.copy( pdi.resolve( "codes/v2-unbound.helixact" ), kettle.resolve( "renewal.helixact" ) );
    Run status = run( "status" );
    assertEquals( status.out + status.err, 0, status.exit );
    assertTrue( status.out, status.out.startsWith( "Licensed: customer=TEST-ONLY Golden Customer" ) );
    assertTrue( status.out, status.out.contains( "license id=7e570000-0000-4000-8000-000000000003" ) );
    assertTrue( status.out, status.out.contains( "Instances: " ) );
    assertTrue( Files.exists( kettle.resolve( "renewal.helixact.installed" ) ) );
    assertFalse( Files.exists( kettle.resolve( "renewal.helixact" ) ) );
  }

  /** The license can also come from the environment, as in containers. */
  @Test
  public void licenseFromTheEnvironment() throws Exception {
    Run status = run( new String[] { "HELIX_LICENSE", GoldenLicenses.text( "v1-unbound.helixact" ).trim() },
      "status" );
    assertEquals( status.out + status.err, 0, status.exit );
    assertTrue( status.out, status.out.startsWith( "Licensed: customer=TEST-ONLY Golden Customer" ) );
  }

  @Test
  public void requestForThisMachine() throws Exception {
    Run request = run( "request", "codes/v1-key.txt", "--out", "request.txt" );
    Assume.assumeFalse( "this machine has no stable identity (a container?)",
      request.err.contains( "no stable identity" ) );
    assertEquals( request.err, 0, request.exit );
    assertTrue( request.out, request.out.startsWith( "Activation request written to request.txt." ) );
    String code = new String( Files.readAllBytes( pdi.resolve( "request.txt" ) ), StandardCharsets.US_ASCII ).trim();
    assertTrue( code, code.startsWith( ActivationRequest.PREFIX ) );
    ActivationRequest decoded = ActivationRequest.decode( code );
    assertEquals( GoldenLicenses.id( 1 ), decoded.getEntitlement().getPayload().getLicenseId() );
    // the request is kept as pending until the activation code is installed
    assertTrue( Files.exists( licenseFile().resolveSibling( ".helix-license.pending" ) ) );
  }

  // --- helpers --------------------------------------------------------------------------------------------------------

  private Path licenseFile() {
    return home.resolve( ".kettle" ).resolve( ".helix-license" );
  }

  private static final class Run {
    final int exit;
    final String out;
    final String err;

    Run( int exit, String out, String err ) {
      this.exit = exit;
      this.out = out;
      this.err = err;
    }
  }

  private Run run( String... args ) throws Exception {
    return run( new String[ 0 ], args );
  }

  private Run run( String[] env, String... args ) throws Exception {
    List<String> command = new java.util.ArrayList<>( Arrays.asList( "sh", pdi.resolve( "license.sh" ).toString() ) );
    command.addAll( Arrays.asList( args ) );
    ProcessBuilder builder = new ProcessBuilder( command ).directory( pdi.toFile() );
    Map<String, String> environment = builder.environment();
    environment.remove( "HELIX_LICENSE" );
    environment.remove( "HELIX_LICENSE_FILE" );
    environment.remove( "PENTAHO_JAVA" );
    environment.put( "KETTLE_HOME", home.toString() );
    environment.put( "HOME", home.toString() );
    environment.put( "PENTAHO_JAVA_HOME", System.getProperty( "java.home" ) );
    for ( int i = 0; i + 1 < env.length; i += 2 ) {
      environment.put( env[ i ], env[ i + 1 ] );
    }
    Path out = Files.createTempFile( pdi, "out", ".txt" );
    Path err = Files.createTempFile( pdi, "err", ".txt" );
    Process process = builder.redirectOutput( out.toFile() ).redirectError( err.toFile() ).start();
    process.getOutputStream().close();
    if ( !process.waitFor( 60, TimeUnit.SECONDS ) ) {
      process.destroyForcibly();
      throw new AssertionError( "license.sh " + String.join( " ", args ) + " did not finish" );
    }
    return new Run( process.exitValue(), new String( Files.readAllBytes( out ), StandardCharsets.UTF_8 ),
      new String( Files.readAllBytes( err ), StandardCharsets.UTF_8 ) );
  }

  /**
   * license.sh and set-pentaho-env.sh as the PDI assembly ships them. The scripts live in Kettle, not in this
   * library: run with {@code -Dlicense.kettle.dir=<a Kettle checkout>} to test them here; skipped otherwise.
   */
  private static Path assemblyFile( String name ) {
    Path module = Paths.get( System.getProperty( "basedir", System.getProperty( "user.dir" ) ) );
    String kettle = System.getProperty( "license.kettle.dir", "" ).trim();
    Path kettleDir = kettle.isEmpty() ? module.resolve( ".." ) : Paths.get( kettle );
    for ( Path candidate : new Path[] {
      kettleDir.resolve( "assemblies/static/src/main/resources-filtered/" + name ),
      module.resolve( "assemblies/static/src/main/resources-filtered/" + name ) } ) {
      if ( Files.isRegularFile( candidate ) ) {
        return candidate.normalize();
      }
    }
    return null;
  }

  /**
   * The script as it reads once Kettle uses this library: the two lines that name the jar and the command line
   * class. A script that already names them is left as it is.
   */
  static byte[] adopted( byte[] script ) {
    String text = new String( script, java.nio.charset.StandardCharsets.UTF_8 );
    text = text.replace( "kettle-license-", "crosswalk-license-" )
      .replace( "org.pentaho.di.license.cli.LicenseCli", "com.crosswalkdata.license.cli.LicenseCli" );
    return text.getBytes( java.nio.charset.StandardCharsets.UTF_8 );
  }

  /** This module's classes as a jar that trusts the golden test key, put at the resource a release ships its key at. TEST ONLY. */
  private static void testOnlyJar( Path jar ) throws Exception {
    Path classes = Paths.get( LicenseVerifier.class.getProtectionDomain().getCodeSource().getLocation().toURI() );
    Assume.assumeTrue( "the license classes are not in a folder", Files.isDirectory( classes ) );
    try ( OutputStream file = Files.newOutputStream( jar ); JarOutputStream out = new JarOutputStream( file );
          Stream<Path> walk = Files.walk( classes ) ) {
      for ( Path p : (Iterable<Path>) walk.filter( Files::isRegularFile ).sorted()::iterator ) {
        String name = classes.relativize( p ).toString().replace( File.separatorChar, '/' );
        if ( name.equals( KEY_RESOURCE ) ) {
          continue;
        }
        out.putNextEntry( new JarEntry( name ) );
        out.write( Files.readAllBytes( p ) );
        out.closeEntry();
      }
      out.putNextEntry( new JarEntry( KEY_RESOURCE ) );
      out.write( GoldenLicenses.bytes( "TEST-ONLY-public-key.der" ) );
      out.closeEntry();
    }
  }
}
