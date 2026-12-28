package org.basex.io;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;

import javax.xml.transform.stream.*;

import org.basex.core.jobs.*;
import org.basex.util.*;
import org.basex.util.list.*;
import org.xml.sax.*;

/**
 * {@link IO} reference, representing a local file or directory path.
 *
 * @author BaseX Team, BSD License
 * @author Christian Gruen
 */
public final class IOFile extends IO {
  /** Ignore files starting with a dot. */
  public static final FileFilter NO_HIDDEN = file -> !isDotFile(file.getName());
  /** Pattern for valid file names. */
  private static final Pattern VALIDNAME =
      Pattern.compile("^[^\\\\/" + (Prop.WIN ? ":*?\"<>|" : "") + "]+$");

  /** Absolute flag. */
  private final boolean absolute;
  /** File reference. */
  private final File file;

  /**
   * Constructor.
   * @param path path reference
   */
  public IOFile(final Path path) {
    this(path.toFile(), "");
  }

  /**
   * Constructor.
   * @param file file reference
   */
  public IOFile(final File file) {
    this(file, "");
  }

  /**
   * Constructor.
   * @param path file path
   */
  public IOFile(final String path) {
    this(new File(path), path);
  }

  /**
   * Constructor.
   * @param dir parent directory string
   * @param child child directory string
   */
  public IOFile(final String dir, final String child) {
    this(new File(dir, child), child);
  }

  /**
   * Constructor.
   * @param dir directory string
   * @param child child path string
   */
  public IOFile(final IOFile dir, final String child) {
    this(new File(dir.file, child), child);
  }

  /**
   * Constructor.
   * @param file file reference
   * @param last last path segment; if it ends with a slash, it indicates a directory
   */
  public IOFile(final File file, final String last) {
    super(normalize(file.getAbsolutePath(), Strings.endsWith(last, '/') ||
        Strings.endsWith(last, '\\')), false);
    boolean abs = file.isAbsolute();
    // Linux: parent steps cannot be resolved by the file system if they follow a file
    this.file = abs && !file.getPath().contains("..") ? file : new File(pth);
    // Windows: checks if the original file path starts with a slash
    if(!abs && Prop.WIN) {
      final String p = file.getPath();
      abs = Strings.startsWith(p, '/') || Strings.startsWith(p, '\\');
    }
    absolute = abs;
  }

  /**
   * Converts the specified URI to a file path.
   * @param uri URI to be converted
   * @return file path
   */
  static String toPath(final String uri) {
    // fast path: file:/path or file:///path without characters that need to be decoded
    final int ul = uri.length(), fl = FILEPREF.length();
    final int p = uri.startsWith("//", fl) ? fl + 1 : fl - 1;
    if(!uri.startsWith("//", p)) {
      int u = p;
      while(u < ul && plain(uri.charAt(u))) u++;
      if(u == ul) return uri.substring(p);
    }
    try {
      final URI u = new URI(uri);
      final String path = u.getPath(), server = u.getRawAuthority();
      // Windows: preserve server name (UNC path)
      return Prop.WIN && server != null && !server.equalsIgnoreCase("localhost") ?
        "//" + server + path : path;
    } catch(final Exception ex) {
      Util.debug(ex);
      // workaround for URIs with invalid characters
      return uri.replaceAll("(?i)^" + FILEPREF + '*', "/").replaceFirst("^/([A-Za-z]:)", "$1");
    }
  }

  /**
   * Returns the file reference.
   * @return file reference
   */
  public File file() {
    return file;
  }

  /**
   * Creates a new instance of this file.
   * @return success flag
   */
  public boolean touch() {
    try {
      Files.createFile(toPath());
      return true;
    } catch(final IOException ex) {
      Util.debug(ex);
      return false;
    }
  }

  @Override
  public byte[] read() throws IOException {
    return Files.readAllBytes(toPath());
  }

  @Override
  public boolean exists() {
    return file.exists();
  }

  @Override
  public boolean isDir() {
    return file.isDirectory();
  }

  @Override
  public boolean isAbsolute() {
    return absolute;
  }

  @Override
  public boolean isExternal() {
    return true;
  }

  @Override
  public long timeStamp() {
    return file.lastModified();
  }

  /**
   * Returns a limit for timestamps: files with older ones get a new one if they are modified now.
   * @return limit in milliseconds
   */
  public static long timeLimit() {
    // file timestamps may lag behind the system clock (Linux: up to 10 ms)
    return System.currentTimeMillis() - 20;
  }

  /**
   * Returns the timestamp of a file whose contents will be read and cached.
   * @return timestamp, or {@code -1} if subsequent modifications may not change it
   */
  public long cacheStamp() {
    final long ts = timeStamp();
    return ts < timeLimit() || ts > System.currentTimeMillis() ? ts : -1;
  }

  @Override
  public long length() {
    return file.length();
  }

  @Override
  public InputSource inputSource() {
    return new InputSource(url());
  }

  @Override
  public StreamSource streamSource() {
    return new StreamSource(pth);
  }

  @Override
  public InputStream inputStream() throws IOException {
    return Files.newInputStream(toPath());
  }

  /**
   * Returns an output stream and creates missing parent directories.
   * @return output stream
   * @throws IOException I/O exception
   */
  public OutputStream outputStream() throws IOException {
    return outputStream(false);
  }

  /**
   * Returns an output stream and creates missing parent directories.
   * @param append append to an existing file
   * @return output stream
   * @throws IOException I/O exception
   */
  public OutputStream outputStream(final boolean append) throws IOException {
    return Files.newOutputStream(createParent(), StandardOpenOption.CREATE,
      append ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING);
  }

  /**
   * Opens an existing file for random access.
   * @param write open file for reading and writing
   * @return random access file
   * @throws IOException I/O exception
   */
  public RandomAccessFile randomAccess(final boolean write) throws IOException {
    // the write mode would create a missing file
    if(write && !file.exists()) throw new FileNotFoundException(path());
    return new RandomAccessFile(file, write ? "rw" : "r");
  }

  /**
   * Creates missing parent directories.
   * @return path to this file
   * @throws IOException I/O exception
   */
  private Path createParent() throws IOException {
    return createParent(toPath());
  }

  /**
   * Creates missing parent directories of the specified path.
   * @param path path
   * @return path
   * @throws IOException I/O exception
   */
  private static Path createParent(final Path path) throws IOException {
    final Path parent = path.getParent();
    if(parent != null && !Files.isDirectory(parent)) Files.createDirectories(parent);
    return path;
  }

  /**
   * Resolves two paths.
   * @param path file path (relative or absolute)
   * @return resulting path
   */
  public IOFile resolve(final String path) {
    final IOFile f = new IOFile(path);
    return f.absolute ? f : new IOFile(isDir() ? pth : dir(), path);
  }

  /**
   * Recursively creates the directory if it does not exist yet.
   * @return {@code true} if the directory exists or has been created
   */
  public boolean md() {
    return file.exists() || file.mkdirs();
  }

  /**
   * Returns the parent of this file or directory.
   * @return directory or {@code null}
   */
  public IOFile parent() {
    final String parent = file.getParent();
    return parent == null ? null : new IOFile(parent + '/');
  }

  /**
   * Returns the children of the path.
   * @return children
   */
  public IOFile[] children() {
    return children((FileFilter) null);
  }

  /**
   * Returns the children of the path that match the specified regular expression.
   * @param regex regular expression pattern
   * @return children
   */
  public IOFile[] children(final String regex) {
    final Pattern pattern = Pattern.compile(regex, Prop.CASE ? 0 : Pattern.CASE_INSENSITIVE);
    return children(f -> pattern.matcher(f.getName()).matches());
  }

  /**
   * Returns the children of the path that match the specified filter.
   * @param filter file filter (can be {@code null})
   * @return children
   */
  public IOFile[] children(final FileFilter filter) {
    final ArrayList<IOFile> io = new ArrayList<>();
    walk(1, filter, true, (path, attrs) ->
      io.add(new IOFile(path.toFile(), attrs.isDirectory() ? "/" : "")));
    return io.toArray(IOFile[]::new);
  }

  /**
   * Checks if the path is a directory with at least one child.
   * @return result of check
   */
  public boolean hasChildren() {
    try(DirectoryStream<Path> paths = Files.newDirectoryStream(toPath())) {
      return paths.iterator().hasNext();
    } catch(final IOException ex) {
      Util.debug(ex);
      return false;
    }
  }

  /**
   * Returns the relative paths of all descendant files (excluding directories).
   * @return relative paths
   */
  public StringList descendants() {
    return descendants(null);
  }

  /**
   * Returns the relative paths of all descendant non-filtered files (excluding directories).
   * @param filter file filter
   * @return relative paths
   */
  public StringList descendants(final FileFilter filter) {
    final StringList files = new StringList();
    final Path root = file.toPath();
    walk(filter, (path, attrs) ->
      files.add(root.relativize(path).toString().replace(File.separatorChar, '/')));
    return files;
  }

  /**
   * Returns the number of files: {@code 1} for a file, the number of descendants for a directory.
   * @return number of files ({@code 0} if the path does not exist)
   */
  public int files() {
    if(!isDir()) return exists() ? 1 : 0;
    final int[] files = { 0 };
    walk(null, (path, attrs) -> files[0]++);
    return files[0];
  }

  /**
   * Returns the summed size of all regular descendant files.
   * @return size
   */
  public long size() {
    return size(true, null);
  }

  /**
   * Returns the summed size of all regular descendant files.
   * @param links follow links to directories (links to files are always resolved)
   * @param job job for interrupting the operation (can be {@code null})
   * @return size
   */
  public long size(final boolean links, final Job job) {
    final long[] size = { 0 };
    walk(Integer.MAX_VALUE, null, links, (path, attrs) -> {
      if(job != null) job.checkStop();
      BasicFileAttributes atts = attrs;
      if(atts.isSymbolicLink()) {
        try {
          atts = Files.readAttributes(path, BasicFileAttributes.class);
        } catch(final IOException ex) {
          Util.debug(ex);
          return;
        }
      }
      if(atts.isRegularFile()) size[0] += atts.size();
    });
    return size[0];
  }

  /**
   * Visits all children, using the attributes of the directory listing.
   * @param visitor visitor for the name and the attributes of a file or directory
   */
  public void children(final BiConsumer<String, BasicFileAttributes> visitor) {
    walk(1, null, true, (path, attrs) -> visitor.accept(path.getFileName().toString(), attrs));
  }

  /**
   * Visits all non-filtered descendant files, using the attributes of the directory listing.
   * @param filter file filter (can be {@code null})
   * @param visitor visitor for the path and the attributes of a file
   */
  public void walk(final FileFilter filter, final BiConsumer<Path, BasicFileAttributes> visitor) {
    walk(Integer.MAX_VALUE, filter, true, visitor);
  }

  /**
   * Visits all non-filtered descendant files, and the directories at the maximum depth.
   * @param depth maximum depth
   * @param filter file filter (can be {@code null})
   * @param links follow links (otherwise, they are not descended into)
   * @param visitor visitor for the path and the attributes of a file or directory
   */
  private void walk(final int depth, final FileFilter filter, final boolean links,
      final BiConsumer<Path, BasicFileAttributes> visitor) {
    if(!isDir()) return;
    try {
      // the root is resolved even if links are not followed
      final Path root = links ? file.toPath() : file.toPath().toRealPath();
      final FileVisitor<Path> fv = new SimpleFileVisitor<>() {
        @Override
        public FileVisitResult preVisitDirectory(final Path dir, final BasicFileAttributes attrs) {
          return dir.equals(root) || (links || !isLink(attrs)) &&
            (filter == null || filter.accept(dir.toFile())) ? FileVisitResult.CONTINUE :
            FileVisitResult.SKIP_SUBTREE;
        }
        @Override
        public FileVisitResult visitFile(final Path path, final BasicFileAttributes attrs) {
          if(filter == null || filter.accept(path.toFile())) visitor.accept(path, attrs);
          return FileVisitResult.CONTINUE;
        }
        @Override
        public FileVisitResult visitFileFailed(final Path path, final IOException ex) {
          Util.debug(ex);
          return FileVisitResult.CONTINUE;
        }
      };
      if(links) walk(root, depth, fv);
      else Files.walkFileTree(root, Set.of(), depth, fv);
    } catch(final IOException ex) {
      Util.debug(ex);
    }
  }

  /**
   * Walks a file tree, following symbolic links and junctions, and skipping cyclic links.
   * @param root root path
   * @param depth maximum depth
   * @param visitor file visitor
   * @throws IOException I/O exception
   */
  public static void walk(final Path root, final int depth, final FileVisitor<Path> visitor)
      throws IOException {
    walk(root, depth, visitor, new HashSet<>());
  }

  /**
   * Walks a file tree, following symbolic links and junctions, and skipping cyclic links.
   * @param root root path
   * @param depth maximum depth
   * @param visitor file visitor
   * @param targets real paths of the junctions that are currently walked
   * @return {@code true} if the visitor terminated the walk
   * @throws IOException I/O exception
   */
  private static boolean walk(final Path root, final int depth, final FileVisitor<Path> visitor,
      final Set<Path> targets) throws IOException {
    final boolean[] terminated = { false };
    Files.walkFileTree(root, EnumSet.of(FileVisitOption.FOLLOW_LINKS), depth,
        new FileVisitor<>() {
      @Override
      public FileVisitResult preVisitDirectory(final Path dir, final BasicFileAttributes attrs)
          throws IOException {
        return result(visitor.preVisitDirectory(dir, attrs));
      }
      @Override
      public FileVisitResult visitFile(final Path path, final BasicFileAttributes attrs)
          throws IOException {
        // JDK 26+ passes on junctions as files (JDK-8364277)
        if(!isLink(attrs) || !Files.isDirectory(path)) {
          return result(visitor.visitFile(path, attrs));
        }
        final Path target = path.toRealPath();
        if(path.getParent().toRealPath().startsWith(target) || !targets.add(target)) {
          final IOException ex = new FileSystemLoopException(path.toString());
          return result(visitor.visitFileFailed(path, ex));
        }
        try {
          return result(walk(path, depth - root.relativize(path).getNameCount(), visitor, targets) ?
            FileVisitResult.TERMINATE : FileVisitResult.CONTINUE);
        } finally {
          targets.remove(target);
        }
      }
      @Override
      public FileVisitResult visitFileFailed(final Path path, final IOException ex)
          throws IOException {
        return result(visitor.visitFileFailed(path, ex));
      }
      @Override
      public FileVisitResult postVisitDirectory(final Path dir, final IOException ex)
          throws IOException {
        return result(visitor.postVisitDirectory(dir, ex));
      }

      /**
       * Registers the result of the visitor.
       * @param result result
       * @return result
       */
      private FileVisitResult result(final FileVisitResult result) {
        if(result == FileVisitResult.TERMINATE) terminated[0] = true;
        return result;
      }
    });
    return terminated[0];
  }

  /**
   * Writes the specified string as UTF8.
   * @param string string
   * @throws IOException I/O exception
   */
  public void write(final String string) throws IOException {
    write(Token.token(string));
  }

  /**
   * Writes the specified byte array.
   * @param bytes bytes
   * @throws IOException I/O exception
   */
  public void write(final byte[] bytes) throws IOException {
    Files.write(createParent(), bytes);
  }

  /**
   * Writes the specified byte array to a temporary file that atomically replaces this file.
   * @param bytes bytes
   * @throws IOException I/O exception
   */
  public void writeAtomic(final byte[] bytes) throws IOException {
    final IOFile tmp = tmp();
    try {
      tmp.write(bytes);
      replaceWith(tmp);
    } finally {
      tmp.delete();
    }
  }

  /**
   * Replaces this file with the contents of a temporary file.
   * @param tmp temporary file in the same directory
   * @throws IOException I/O exception
   */
  public void replaceWith(final IOFile tmp) throws IOException {
    final Path path = toPath();
    // symbolic links are preserved
    if(!Files.isSymbolicLink(path)) {
      try {
        replace(tmp.toPath(), path);
        return;
      } catch(final IOException ex) {
        // file cannot be replaced (e.g. bind-mounted file): overwrite its contents
        Util.debug(ex);
      }
    }
    write(tmp.inputStream(), outputStream());
  }

  /**
   * Returns a unique temporary file in the directory of this file.
   * @return temporary file
   */
  public IOFile tmp() {
    return new IOFile(pth + '.' + UUID.randomUUID() + TMPSUFFIX);
  }

  /**
   * Writes the specified input. The input stream is not closed; the caller is responsible.
   * @param is input stream
   * @throws IOException I/O exception
   */
  public void write(final InputStream is) throws IOException {
    Files.copy(is, createParent(), StandardCopyOption.REPLACE_EXISTING);
  }

  /**
   * Deletes the file, or the directory and its descendants.
   * @return {@code true} if the file does not exist or has been deleted
   */
  public boolean delete() {
    try {
      delete(toPath(), null);
      return true;
    } catch(final IOException ex) {
      Util.debug(ex);
      return false;
    }
  }

  /**
   * Deletes a path recursively without following symbolic links.
   * @param path path to be deleted
   * @param job job for interrupting the operation (can be {@code null})
   * @throws IOException I/O exception
   */
  public static void delete(final Path path, final Job job) throws IOException {
    Files.walkFileTree(path, new SimpleFileVisitor<>() {
      @Override
      public FileVisitResult preVisitDirectory(final Path dir, final BasicFileAttributes attrs)
          throws IOException {
        // Windows junctions: delete the link, not the target
        if(!isLink(attrs)) return FileVisitResult.CONTINUE;
        delete(dir);
        return FileVisitResult.SKIP_SUBTREE;
      }
      @Override
      public FileVisitResult visitFile(final Path child, final BasicFileAttributes attrs)
          throws IOException {
        if(job != null) job.checkStop();
        delete(child);
        return FileVisitResult.CONTINUE;
      }
      @Override
      public FileVisitResult visitFileFailed(final Path child, final IOException ex)
          throws IOException {
        if(ex instanceof NoSuchFileException) return FileVisitResult.CONTINUE;
        throw ex;
      }
      @Override
      public FileVisitResult postVisitDirectory(final Path dir, final IOException ex)
          throws IOException {
        if(ex != null) throw ex;
        delete(dir);
        return FileVisitResult.CONTINUE;
      }
    });
  }

  /**
   * Deletes a single path and removes a DOS read-only attribute that prevents the deletion.
   * @param path path to be deleted
   * @throws IOException I/O exception
   */
  public static void delete(final Path path) throws IOException {
    try {
      Files.delete(path);
    } catch(final AccessDeniedException ex) {
      final DosFileAttributeView view = Files.getFileAttributeView(path,
          DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
      if(view == null || !view.readAttributes().isReadOnly()) throw ex;
      view.setReadOnly(false);
      Files.delete(path);
    }
  }

  /**
   * Checks if the attributes, read without following links, belong to a symbolic link or junction.
   * @param attrs file attributes
   * @return result of check
   */
  public static boolean isLink(final BasicFileAttributes attrs) {
    return attrs.isSymbolicLink() || Prop.WIN && attrs.isOther();
  }

  /**
   * Resolves an untrusted relative path against a directory, dropping roots, "." and "..".
   * @param dir directory
   * @param path relative path (e.g. the name of an archive entry)
   * @return resolved path, or {@code null} if no segments are left
   * @throws IOException I/O exception
   */
  public static Path resolve(final Path dir, final String path) throws IOException {
    final Path relative;
    try {
      relative = Paths.get(path).normalize();
    } catch(final InvalidPathException ex) {
      throw new IOException(ex);
    }
    Path resolved = dir;
    for(final Path part : relative) {
      final String p = part.toString();
      if(!p.equals("..") && !p.equals(".")) resolved = resolved.resolve(part);
    }
    return resolved.equals(dir) ? null : resolved;
  }

  /**
   * Deletes this directory and its ancestors as long as they are empty.
   * @param root root directory that will be preserved
   */
  public void deleteEmpty(final IOFile root) {
    // File.delete removes a directory only if it is empty
    IOFile dir = this;
    while(dir != null && !dir.file.equals(root.file) && dir.file.delete()) dir = dir.parent();
  }

  /**
   * Copies a file to another target.
   * @param target target
   * @throws IOException I/O exception
   */
  public void copyTo(final IOFile target) throws IOException {
    // copy via stream: a path-based copy locks out readers (database files are opened in rw mode)
    try(InputStream in = inputStream()) {
      target.write(in);
    }
  }

  /**
   * Moves or renames a file or directory and creates missing parent directories of the target.
   * @param target target
   * @param replace replace an existing target file
   * @throws IOException I/O exception
   */
  public void moveTo(final IOFile target, final boolean replace) throws IOException {
    move(toPath(), target.createParent(), replace);
  }

  /**
   * Moves a file or directory, merges directories, and rejects existing target files.
   * @param target target
   * @throws IOException I/O exception
   */
  public void mergeTo(final IOFile target) throws IOException {
    // paths may overlap: move via an intermediate path, move back if this fails
    final IOFile parent = parent(), tmp = new IOFile(parent, UUID.randomUUID().toString());
    moveTo(tmp, false);
    final Path src = tmp.toPath(), trg = target.toPath();
    try {
      // merge directories: skip those that do not exist in the target
      if(tmp.isDir() && target.isDir() ? !tmp.descendants(
          f -> Files.exists(trg.resolve(src.relativize(f.toPath())))).isEmpty() :
          target.exists()) throw new FileAlreadyExistsException(target.path());
      relocate(src, trg, false, null);
    } catch(final IOException ex) {
      // discard new directories that may block the source path
      final IOFile dir = target.parent();
      if(dir.isDir()) dir.deleteEmpty(parent);
      try {
        relocate(src, toPath(), false, null);
      } catch(final IOException ex2) {
        ex.addSuppressed(ex2);
      }
      throw ex;
    }
  }

  /**
   * Moves a file or directory, handling case-only renames via an intermediate path.
   * @param src source path
   * @param trg target path
   * @param replace replace an existing target file
   * @throws IOException I/O exception
   */
  public static void move(final Path src, final Path trg, final boolean replace)
      throws IOException {
    final CopyOption[] options = replace ?
      new CopyOption[] { StandardCopyOption.REPLACE_EXISTING } : new CopyOption[0];
    final String s = src.getFileName().toString(), t = trg.getFileName().toString();
    if(s.equals(t) || !s.equalsIgnoreCase(t) || !Objects.equals(src.getParent(), trg.getParent())) {
      if(replace && !Files.isDirectory(trg, LinkOption.NOFOLLOW_LINKS)) {
        replace(src, trg);
      } else {
        Files.move(src, trg, options);
      }
    } else {
      // case-only rename: move via an intermediate path, restore the source if this fails
      final Path tmp = src.resolveSibling(UUID.randomUUID().toString());
      Files.move(src, tmp);
      try {
        Files.move(tmp, trg, options);
      } catch(final IOException ex) {
        try {
          Files.move(tmp, src);
        } catch(final IOException ex2) {
          ex.addSuppressed(ex2);
        }
        throw ex;
      }
    }
  }

  /**
   * Moves a file and atomically replaces an existing target file.
   * @param src source path
   * @param trg target path
   * @throws IOException I/O exception
   */
  private static void replace(final Path src, final Path trg) throws IOException {
    // Windows: REPLACE_EXISTING deletes the target first, which is then missing for readers
    for(int r = 0; r < 100; r++) {
      try {
        Files.move(src, trg, StandardCopyOption.ATOMIC_MOVE);
        return;
      } catch(final AtomicMoveNotSupportedException ex) {
        Util.debug(ex);
        break;
      } catch(final AccessDeniedException ex) {
        // Windows: the target is opened by another reader
        Util.debug(ex);
        Performance.sleep(1);
      }
    }
    Files.move(src, trg, StandardCopyOption.REPLACE_EXISTING);
  }

  /**
   * Copies or moves a file or directory recursively and merges directories with existing ones.
   * @param src source path
   * @param trg target path
   * @param copy copy (resolving links) or move (keeping links)
   * @param job job for interrupting the operation (can be {@code null})
   * @throws IOException I/O exception
   */
  public static void relocate(final Path src, final Path trg, final boolean copy, final Job job)
      throws IOException {
    transfer(src, createParent(trg), copy, job);
  }

  /**
   * Copies or moves a file or directory recursively to a target with an existing parent.
   * @param src source path
   * @param trg target path
   * @param copy copy (resolving links) or move (keeping links)
   * @param job job for interrupting the operation (can be {@code null})
   * @throws IOException I/O exception
   */
  private static void transfer(final Path src, final Path trg, final boolean copy, final Job job)
      throws IOException {

    if(job != null) job.checkStop();
    final BasicFileAttributes attrs = Files.readAttributes(src, BasicFileAttributes.class,
        LinkOption.NOFOLLOW_LINKS);
    final boolean dir = isLink(attrs) ? copy && Files.isDirectory(src) : attrs.isDirectory();
    if(dir) {
      if(!Files.exists(trg)) {
        // move: rename directory as a whole if possible
        if(!copy) {
          try {
            move(src, trg, false);
            return;
          } catch(final IOException ex) {
            Util.debug(ex);
          }
        }
        Files.createDirectory(trg);
      }
      try(DirectoryStream<Path> children = Files.newDirectoryStream(src)) {
        for(final Path child : children) {
          transfer(child, trg.resolve(child.getFileName()), copy, job);
        }
      }
      if(!copy) delete(src);
    } else if(copy) {
      Files.copy(src, trg, StandardCopyOption.REPLACE_EXISTING);
    } else {
      move(src, trg, true);
    }
  }

  @Override
  public boolean eq(final IO io) {
    return io instanceof IOFile && equals(pth, io.pth);
  }

  /**
   * Checks if the specified file is this directory or one of its descendants.
   * @param io file to check
   * @return result of check
   */
  public boolean contains(final IOFile io) {
    final int dl = pth.length() - (Strings.endsWith(pth, '/') ? 1 : 0);
    final String path = io.pth;
    return path.regionMatches(!Prop.CASE, 0, pth, 0, dl) &&
      (path.length() == dl || path.charAt(dl) == '/');
  }

  /**
   * Checks if this file and the specified file are the same existing file on the file system.
   * @param io file to compare
   * @return result of check
   */
  public boolean sameFile(final IOFile io) {
    try {
      return Files.isSameFile(toPath(), io.toPath());
    } catch(final IOException ignore) {
      return false;
    }
  }

  @Override
  public boolean equals(final Object obj) {
    return obj instanceof final IOFile iofile && pth.equals(iofile.pth);
  }

  @Override
  public int hashCode() {
    return pth.hashCode();
  }

  @Override
  public String url() {
    try {
      final String path = Strings.startsWith(pth, '/') ? pth : '/' + pth;
      return new URI(FILESCHEME, "", path, null).toString();
    } catch(final URISyntaxException ex) {
      throw Util.notExpected(ex);
    }
  }

  /**
   * Opens the file externally.
   * @throws IOException I/O exception
   */
  public void open() throws IOException {
    final String[] args;
    if(Prop.WIN) {
      args = new String[] { "rundll32", "url.dll,FileProtocolHandler", pth };
    } else if(Prop.MAC) {
      args = new String[] { "/usr/bin/open", pth };
    } else {
      args = new String[] { "xdg-open", pth };
    }
    new ProcessBuilder(args).directory(parent().file).start();
  }

  /**
   * Returns a native file path representation. If normalization fails, returns the original path.
   * @return path
   */
  public IOFile normalize() {
    try {
      final Path path = toPath().toRealPath();
      return new IOFile(path + (Files.isDirectory(path) ? "/" : ""));
    } catch(final IOException ex) {
      Util.debug(ex);
      return this;
    }
  }

  /**
   * Checks if a file with the specified name and attributes is hidden.
   * @param name file name
   * @param attrs attributes of the directory listing
   * @return result of check
   */
  public static boolean isHidden(final String name, final BasicFileAttributes attrs) {
    return isDotFile(name) || name.equals("node_modules") ||
        attrs instanceof final DosFileAttributes dos && dos.isHidden();
  }

  /**
   * Checks if a file name starts with a dot.
   * @param name file name
   * @return result of check
   */
  public static boolean isDotFile(final String name) {
    return Strings.startsWith(name, '.');
  }

  /**
   * Checks if a file with the specified name indicates that its parent directory can be ignored.
   * @param name file name
   * @return result of check
   */
  public static boolean ignore(final String name) {
    return name.equals(IGNORESUFFIX);
  }

  // STATIC METHODS ===============================================================================

  /**
   * Returns a {@link Path} instance of this file.
   * @return path
   * @throws IOException I/O exception
   */
  private Path toPath() throws IOException {
    try {
      return Paths.get(pth);
    } catch(final InvalidPathException ex) {
      throw new IOException(ex);
    }
  }

  /**
   * Checks if the specified string is a valid file name.
   * @param name file name
   * @return result of check
   */
  public static boolean isValidName(final String name) {
    return VALIDNAME.matcher(name).matches();
  }

  /**
   * Checks if the specified string is a valid file reference.
   * @param path path string
   * @return result of check
   */
  public static boolean isValid(final String path) {
    // check if path starts with Windows drive letter
    final int c = path.indexOf(':');
    return c == -1 || !Prop.WIN || c == 1 && Token.letter(path.charAt(0)) &&
        (path.indexOf('/') == 2 || path.indexOf('\\') == 2);
  }

  /**
   * Converts a name filter (glob) to a regular expression.
   * @param glob filter
   * @return regular expression
   */
  public static String regex(final String glob) {
    return regex(glob, true);
  }

  /**
   * Converts a file filter (glob) to a regular expression. A filter may
   * contain asterisks (*) and question marks (?); commas (,) are used to
   * separate multiple filters. The case is ignored, depending on the operating system.
   * @param glob filter
   * @param substring accept substring in the result
   * @return regular expression
   */
  public static String regex(final String glob, final boolean substring) {
    final StringBuilder sb = new StringBuilder();
    for(final String globs : Strings.split(glob, ',')) {
      final String glb = globs.trim();
      if(!sb.isEmpty()) sb.append('|');
      // loop through single pattern
      boolean suffix = false;
      final int gl = glb.length();
      for(int g = 0; g < gl; g++) {
        char ch = glb.charAt(g);
        if(ch == '*') {
          // don't allow other dots if pattern ends with a dot
          suffix = true;
          sb.append(Strings.endsWith(glb, '.') ? "[^.]" : ".");
        } else if(ch == '?') {
          ch = '.';
          suffix = true;
        } else if(ch == '.') {
          suffix = true;
          // last character is dot: disallow file suffix
          if(g + 1 == gl) break;
          sb.append('\\');
        } else if(!Character.isLetterOrDigit(ch)) {
          sb.append('\\');
        }
        sb.append(ch);
      }
      if(!suffix && substring) sb.append(".*");
    }
    return (Prop.CASE ? "" : "(?iu)") + sb;
  }

  // PRIVATE METHODS ==============================================================================

  /**
   * Checks if the specified character can be adopted unchanged from a URI path.
   * @param ch character
   * @return result of check
   */
  private static boolean plain(final char ch) {
    return ch >= 'a' && ch <= 'z' || ch >= 'A' && ch <= 'Z' || ch >= '0' && ch <= '9' ||
        Strings.contains("/:.-_~", ch);
  }

  /**
   * Returns a normalized file path.
   * @param path input path
   * @param directory directory flag
   * @return path
   */
  private static String normalize(final String path, final boolean directory) {
    final int pl = path.length();
    final StringBuilder sb = new StringBuilder(pl + 3);
    if(path.startsWith("\\\\") || path.startsWith("//")) sb.append("//");
    final int start = sb.length();
    for(int s = 0, e; s <= pl; s = e + 1) {
      e = s;
      while(e < pl && path.charAt(e) != '/' && path.charAt(e) != '\\') e++;
      final int len = e - s;
      final boolean first = sb.length() == start;
      if(len == 2 && path.startsWith("..", s) && !first) {
        // parent step: remove last segment unless it contains a colon
        final int last = Math.max(sb.lastIndexOf("/") + 1, start);
        if(sb.indexOf(":", last) == -1) sb.setLength(Math.max(last - 1, start));
      } else if(len > 1 || len == 1 && path.charAt(s) != '.') {
        // skip empty and self steps, switch first Windows letter to upper case
        if(!first || path.startsWith("/")) sb.append('/');
        final char ch = path.charAt(s);
        sb.append(first && len > 1 && path.charAt(s + 1) == ':' ? Character.toUpperCase(ch) : ch);
        sb.append(path, s + 1, e);
      }
    }

    // add slash if original file ends with a slash, or if path is a root directory
    boolean dir = directory || sb.isEmpty();
    if(!dir && Prop.WIN && sb.length() == 2) {
      final char c = Character.toLowerCase(sb.charAt(0));
      dir = c >= 'a' && c <= 'z' && sb.charAt(1) == ':';
    }
    if(dir) sb.append('/');

    return sb.toString();
  }
}
