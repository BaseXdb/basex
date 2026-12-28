package org.basex.gui.view.project;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.basex.*;
import org.basex.io.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Test;

/**
 * Tests for checking the XQuery files of a project.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class ProjectChecksTest extends SandboxTest {
  /** Project directory. */
  private static final IOFile DIR = new IOFile(sandbox(), "project");
  /** Library module. */
  private static final String LIB = "module namespace a = 'a'; declare function a:f() { 1 };";
  /** Results. */
  private ProjectChecks checks;

  /**
   * Creates a project.
   */
  @BeforeEach public void init() {
    assertTrue(DIR.delete());
    write("a.xqm", LIB);
    write("b.xqm", "module namespace b = 'b'; import module namespace a = 'a' at 'a.xqm'; " +
      "declare function b:f() { a:f() };");
    write("c.xq", "import module namespace b = 'b' at 'b.xqm'; b:f()");
    write("d.xq", "1");
    final ArrayList<String> paths = new ArrayList<>();
    for(final IOFile file : DIR.children()) paths.add(file.path());
    checks = new ProjectChecks(paths).update(List.of(), context, () -> false);
    errors();
  }

  /** Direct and indirect imports of a changed module. */
  @Test public void imports() {
    save("a.xqm", "module namespace a = 'a';");
    errors("b.xqm", "c.xq");
    save("a.xqm", "module namespace a = 'a'; <a>");
    errors("a.xqm", "b.xqm", "c.xq");
    save("a.xqm", LIB);
    errors();
  }

  /** Imports that are added and removed. */
  @Test public void dependencies() {
    save("d.xq", "import module namespace a = 'a' at 'a.xqm'; a:f()");
    save("c.xq", "1");
    errors();
    save("a.xqm", "module namespace a = 'a';");
    errors("b.xqm", "d.xq");
  }

  /** Missing modules. */
  @Test public void missing() {
    save("d.xq", "import module namespace x = 'x' at 'x.xqm'; x:f()");
    errors("d.xq");
    save("x.xqm", "module namespace x = 'x'; declare function x:f() { 1 };");
    errors();
    assertTrue(new IOFile(DIR, "x.xqm").delete());
    update("x.xqm");
    errors("d.xq");
  }

  /** Only files that depend on the changed module are checked. */
  @Test public void independent() {
    // the change cannot be detected if the timestamp is the same
    final IOFile file = new IOFile(DIR, "d.xq");
    final long time = file.timeStamp();
    write("d.xq", "<d>");
    assertTrue(file.file().setLastModified(time));
    save("a.xqm", LIB);
    errors();
  }

  /** Files that are modified or deleted by other applications. */
  @Test public void external() {
    modify("a.xqm", "module namespace a = 'a';");
    modify("d.xq", "<d>");
    save("e.xq", "1");
    errors("b.xqm", "c.xq", "d.xq");
    modify("a.xqm", LIB);
    assertTrue(new IOFile(DIR, "d.xq").delete());
    save("e.xq", "2");
    errors();
  }

  /** Files that temporarily cannot be read. */
  @Test public void unreadable() {
    // directories cannot be read
    final IOFile file = new IOFile(DIR, "d.xq");
    assertTrue(file.delete());
    assertTrue(file.md());
    final long time = file.timeStamp();
    update("d.xq");
    errors();
    // the timestamp does not change if a file gets readable
    assertTrue(file.delete());
    write("d.xq", "<d>");
    assertTrue(file.file().setLastModified(time));
    save("a.xqm", LIB);
    errors("d.xq");
  }

  /** Files that are temporarily missing. */
  @Test public void restored() {
    assertTrue(new IOFile(DIR, "d.xq").delete());
    save("a.xqm", LIB);
    errors();
    write("d.xq", "<d>");
    save("a.xqm", LIB);
    errors("d.xq");
  }

  /** Imported modules that temporarily cannot be read. */
  @Test public void unreadableImport() {
    // directories cannot be read
    final IOFile file = new IOFile(DIR, "x.xqm");
    assertTrue(file.md());
    final long time = file.timeStamp();
    save("d.xq", "import module namespace x = 'x' at 'x.xqm'; x:f()");
    errors("d.xq");
    // the timestamp does not change if a file gets readable
    assertTrue(file.delete());
    write("x.xqm", "module namespace x = 'x'; declare function x:f() { 1 };");
    assertTrue(file.file().setLastModified(time));
    save("a.xqm", LIB);
    errors();
  }

  /** Modules without location that are added to the repository. */
  @Test public void repository() {
    save("d.xq", "import module namespace x = 'project-x'; x:f()");
    errors("d.xq");
    final IOFile file = new IOFile(context.soptions.repoPath(), "project-x.xqm");
    write(file, "module namespace x = 'project-x'; declare function x:f() { 1 };");
    try {
      save("a.xqm", LIB);
      errors();
    } finally {
      assertTrue(file.delete());
    }
  }

  /** Modules that may have been modified while they were checked. */
  @Test public void modifiedWhileChecking() {
    final IOFile file = new IOFile(DIR, "a.xqm");
    final long time = System.currentTimeMillis() + 60000;
    assertTrue(file.file().setLastModified(time));
    update("a.xqm");
    errors();
    write("a.xqm", "module namespace a = 'a';");
    assertTrue(file.file().setLastModified(time));
    save("d.xq", "2");
    errors("b.xqm", "c.xq");
  }

  /** Saved modules with unchanged timestamps. */
  @Test public void sameTimestamp() {
    final IOFile file = new IOFile(DIR, "a.xqm");
    final long time = System.currentTimeMillis() - 60000;
    assertTrue(file.file().setLastModified(time));
    update("a.xqm");
    errors();
    write("a.xqm", "module namespace a = 'a';");
    assertTrue(file.file().setLastModified(time));
    update("a.xqm");
    errors("b.xqm", "c.xq");
  }

  /** Superseded checks are continued, and saved files are checked first. */
  @Test public void stopped() {
    write("a.xqm", "module namespace a = 'a';");
    write("d.xq", "<d>");
    final String d = new IOFile(DIR, "d.xq").path();
    final int[] count = { 0 };
    checks = checks.update(List.of(d), context, () -> count[0]++ > 0);
    errors("d.xq");
    checks = checks.update(List.of(), context, () -> false);
    errors("b.xqm", "c.xq", "d.xq");
  }

  /**
   * Compares the erroneous files.
   * @param names expected file names
   */
  private void errors(final String... names) {
    assertEquals(List.of(names), checks.errors.keySet().stream().
      map(path -> new IOFile(path).name()).toList());
  }

  /**
   * Writes a file and updates the results.
   * @param name file name
   * @param query query string
   */
  private void save(final String name, final String query) {
    write(name, query);
    update(name);
  }

  /**
   * Writes a file with a new timestamp.
   * @param name file name
   * @param query query string
   */
  private static void modify(final String name, final String query) {
    final IOFile file = new IOFile(DIR, name);
    final long time = file.timeStamp();
    write(name, query);
    assertTrue(file.file().setLastModified(time + 2000));
  }

  /**
   * Updates the results.
   * @param name name of the changed file
   */
  private void update(final String name) {
    checks = checks.update(List.of(new IOFile(DIR, name).path()), context, () -> false);
  }

  /**
   * Writes a file.
   * @param name file name
   * @param query query string
   */
  private static void write(final String name, final String query) {
    write(new IOFile(DIR, name), query);
  }
}
