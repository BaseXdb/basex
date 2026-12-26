package org.basex.build;

import static org.basex.core.Text.*;

import java.io.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;
import java.util.zip.*;

import org.basex.core.*;
import org.basex.core.MainOptions.MainParser;
import org.basex.data.*;
import org.basex.io.*;
import org.basex.io.in.*;
import org.basex.util.*;
import org.basex.util.list.*;

/**
 * This class recursively scans files and directories and parses all
 * relevant files.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class DirParser extends Parser {
  /** Number of skipped files to log. */
  private static final int SKIPLOG = 10;
  /** Skipped files. */
  private final StringList skipped = new StringList();
  /** File pattern. */
  private final Pattern filter;
  /** Root directory. */
  private final String dir;
  /** Original path. */
  private final String original;

  /** Parse archives in directories. */
  private final boolean archives;
  /** Skip corrupt files in directories. */
  private final boolean skipCorrupt;
  /** Add ignored files as binary files. */
  private final boolean addBinary;
  /** DTD parsing. */
  private final boolean dtd;
  /** Binary parsing. */
  private final boolean binaryParser;
  /** Archive name. */
  private final boolean archiveName;

  /** Filter for resource paths. */
  private Predicate<String> pathFilter = path -> true;
  /** Parse resources in subdirectories. */
  private boolean recursive = true;
  /** Last source. */
  private IO lastSrc;
  /** Parser reference (can be {@code null}). */
  private Parser parser;
  /** Resource counter. */
  private int resources;

  /**
   * Constructor.
   * @param source input source
   * @param options main options
   */
  public DirParser(final IO source, final MainOptions options) {
    super(source, options);

    final boolean isDir = source instanceof IOFile && source.isDir();
    if(isDir) {
      dir = source.path().replaceAll("/$", "") + '/';
      original = dir;
    } else {
      dir = source.dir();
      original = source.path();
    }
    skipCorrupt = options.get(MainOptions.SKIPCORRUPT);
    archives = options.get(MainOptions.ADDARCHIVES);
    archiveName = options.get(MainOptions.ARCHIVENAME);
    addBinary = options.get(MainOptions.ADDRAW);
    dtd = options.get(MainOptions.DTD);
    binaryParser = options.get(MainOptions.PARSER) == MainParser.RAW;
    filter = !isDir && !source.isArchive() ? null :
      Pattern.compile(IOFile.regex(options.get(MainOptions.CREATEFILTER)));
  }

  /**
   * Checks if files may be stored as binary resources.
   * @return result of check
   */
  public boolean raw() {
    return binaryParser || addBinary && filter != null;
  }

  /**
   * Assigns a filter for the resources to be parsed.
   * @param subdirs include resources in subdirectories
   * @param uris filter for resource URIs (can be {@code null})
   */
  public void filter(final boolean subdirs, final Predicate<String> uris) {
    final IO root = IO.get(original);
    recursive = subdirs;
    pathFilter = path -> (subdirs || path.indexOf('/') == -1) &&
        (uris == null || uris.test(root.merge(path).url()));
  }

  /**
   * Returns the files of a directory that are parsed as XML documents.
   * @return files, or {@code null} if they can only be determined by parsing the input
   */
  public ArrayList<IOFile> files() {
    if(!(source instanceof final IOFile file && file.isDir()) || skipCorrupt) return null;
    final ArrayList<IOFile> files = new ArrayList<>();
    // the binary parser stores all files as binaries
    if(binaryParser) return files;
    for(final String path : paths(file)) {
      final IOFile input = new IOFile(file, path);
      // archive entries are only known after parsing
      if(archives && input.isArchive()) return null;
      if(pathFilter.test(path) && include(input.name())) files.add(input);
    }
    return files;
  }

  /**
   * Returns the files of a directory that are not parsed as XML documents or archives.
   * @return files
   */
  public ArrayList<IOFile> others() {
    final ArrayList<IOFile> files = new ArrayList<>();
    if(source instanceof final IOFile file && file.isDir()) {
      for(final String path : paths(file)) {
        final IOFile input = new IOFile(file, path);
        if(pathFilter.test(path) && !(archives && input.isArchive()) &&
            (binaryParser || !include(input.name()))) files.add(input);
      }
    }
    return files;
  }

  /**
   * Checks if a file passes the name filter pattern.
   * @param name file name
   * @return result of check
   */
  private boolean include(final String name) {
    return filter == null || filter.matcher(name).matches();
  }

  /**
   * Returns the relative paths of the files of a directory to be parsed.
   * @param file directory
   * @return paths
   */
  private StringList paths(final IOFile file) {
    if(recursive) return file.descendants();
    final StringList paths = new StringList();
    file.children((name, attrs) -> {
      if(!attrs.isDirectory()) paths.add(name);
    });
    return paths;
  }

  @Override
  public void parse(final Builder build) throws IOException {
    build.meta.inputsize = 0;
    build.meta.original = original;
    if(source instanceof final IOFile file && file.isDir()) {
      for(final String path : paths(file)) parse(build, new IOFile(file, path));
    } else {
      parse(build, source);
    }
  }

  /**
   * Parses the specified file.
   * @param builder builder
   * @param input current input
   * @throws IOException I/O exception
   */
  private void parse(final Builder builder, final IO input) throws IOException {
    if(archives && input.isArchive()) {
      String name = input.name().toLowerCase(Locale.ENGLISH);
      final Compression compr = Compression.file(name);
      try(InputStream in = input.inputStream();
          InputStream cin = compr != null ? compr.input(in) : in) {
        if(name.endsWith(IO.TARSUFFIX) || compr != null && compr.tar(name)) {
          // process TAR files
          try(TarInputStream is = new TarInputStream(cin)) {
            for(TarEntry te; (te = is.getNextEntry()) != null;) {
              if(!te.isDirectory()) parseEntry(builder, is, te.getName(), te.getSize(), input);
            }
          }
        } else if(compr != null) {
          // process compressed file
          // generate filename (the optional filename cannot be retrieved from the input stream):
          // drop archive suffix, add .xml if no suffix remains
          name = input.name().replaceAll("\\.[^.]+$", "");
          if(!Strings.contains(name, '.')) name += IO.XMLSUFFIX;
          parseEntry(builder, cin, name, -1, input);
        } else {
          // process ZIP archive
          try(ZipInputStream is = new ZipInputStream(cin, Strings.CP437)) {
            for(ZipEntry ze; (ze = is.getNextEntry()) != null;) {
              if(!ze.isDirectory()) {
                parseEntry(builder, is, Strings.canonical(ze.getName()), ze.getSize(), input);
              }
            }
          }
        }
      }
    } else {
      // process regular file
      source = input;
      parseResource(builder);
    }
  }

  /**
   * Parses an archive entry, or skips it if its path is invalid.
   * @param builder builder instance
   * @param is input stream
   * @param path path inside archive
   * @param size size of the entry ({@code -1} if unknown)
   * @param input input
   * @throws IOException I/O exception
   */
  private void parseEntry(final Builder builder, final InputStream is, final String path,
      final long size, final IO input) throws IOException {
    final String norm = MetaData.normPath(path);
    if(norm == null || norm.isEmpty()) {
      skipped.add(input.path() + '/' + path);
      return;
    }
    // parsers must not close the archive stream
    final InputStream in = new FilterInputStream(is) {
      @Override
      public void close() { }
    };
    source = new IOStream(in, archiveName ? input.path() + '/' + norm : norm);
    source.length(size);
    parseResource(builder);
  }

  /**
   * Parses the current source.
   * @param builder builder instance
   * @throws IOException I/O exception
   */
  private void parseResource(final Builder builder) throws IOException {
    builder.checkStop();

    // use global target as path prefix
    final String name = source.name();
    String targ = target;

    // add relative path without root (prefix) and file name (suffix)
    String path = source.path();
    if(path.endsWith('/' + name)) {
      path = path.substring(0, path.length() - name.length());
      if(path.startsWith(dir)) path = path.substring(dir.length());
      targ = (targ + path).replace("//", "/");
    }

    // skip resources that do not pass the path filter
    if(!pathFilter.test(targ + name)) return;

    // check if file passes the name filter pattern
    final boolean include = include(name);

    if(include ? binaryParser : addBinary) {
      // store input in binary format if binary parser was chosen, or if file was included otherwise
      builder.binary(targ + name, source);
    } else if(include) {
      // store input as XML
      boolean ok = true;
      IO in = source;
      if(skipCorrupt) {
        // parse file twice to ensure that it is well-formed
        try {
          // cache file contents to facilitate or speed up a second run
          if(!(source instanceof IOContent || dtd)) {
            in = new IOContent(source.read());
            in.name(name);
          }
          parser = Parser.singleParser(in, options, targ);
          MemBuilder.build("", parser);
        } catch(final IOException ex) {
          Util.debug(ex);
          skipped.add(source.path());
          ok = false;
        }
      }

      // parse file
      if(ok) {
        parser = Parser.singleParser(in, options, targ);
        parser.parse(builder);
      }
      parser = null;
    }

    // sum meta data file size
    final long l = source.length();
    if(l != -1) builder.meta.inputsize += l;

    // debugging: increment number of processed resources
    if(Prop.debug && (++resources & 0x3FF) == 0) Util.err(";");
  }

  @Override
  public String info() {
    final TokenBuilder tb = new TokenBuilder();
    if(!skipped.isEmpty()) {
      tb.add(SKIPPED).add(COL).add(NL);
      final int s = skipped.size();
      for(int i = 0; i < s && i < SKIPLOG; i++) {
        tb.add(LI).add(skipped.get(i)).add(NL);
      }
      if(s > SKIPLOG) {
        tb.add(LI).addExt(MORE_SKIPPED_X, s - SKIPLOG).add(NL);
      }
    }
    return tb.toString();
  }

  @Override
  public String detailedInfo() {
    return parser != null ? parser.detailedInfo() : source.path();
  }

  @Override
  public double progressInfo() {
    if(parser != null) return parser.progressInfo();
    if(lastSrc == source) return 1;
    lastSrc = source;
    return Math.random();
  }

  @Override
  public void close() throws IOException {
    if(parser != null) parser.close();
  }
}
