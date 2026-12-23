package org.basex.query.util.pkg;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import org.basex.io.*;
import org.basex.util.*;

/**
 * Class loader cache. The class loaders work on private copies of the jar files: classes are
 * loaded lazily, and the original files may be replaced or deleted while they are in use.
 *
 * @author BaseX Team, BSD License
 * @author Gunther Rademacher
 */
final class ClassLoaderCache {
  /** Default class loader. */
  private static final ClassLoader LOADER = ClassLoaderCache.class.getClassLoader();
  /** Class loaders by key. */
  private static final HashMap<List<String>, Loader> CACHE = new HashMap<>();

  /** Private constructor. */
  private ClassLoaderCache() {
  }

  /**
   * Acquires a cache entry for a module, replacing it if its files or dependencies have changed.
   * @param fileUrls URLs
   * @param deps loaders of the packages the module depends on
   * @return cache entry
   * @throws IOException I/O exception
   */
  static synchronized Loader acquire(final List<String> fileUrls, final List<Loader> deps)
      throws IOException {
    final List<String> keys = new ArrayList<>(fileUrls);
    keys.sort(null);
    final int n = keys.size();
    final IOFile[] files = new IOFile[n];
    final long[] stamps = new long[n * 2];
    for(int i = 0; i < n; i++) {
      files[i] = (IOFile) IO.get(keys.get(i));
      final BasicFileAttributes attrs = Files.readAttributes(files[i].file().toPath(),
          BasicFileAttributes.class);
      stamps[i * 2] = attrs.lastModifiedTime().toMillis();
      stamps[i * 2 + 1] = attrs.size();
    }
    final Loader cached = CACHE.get(keys);
    if(cached != null && Arrays.equals(cached.stamps, stamps) && cached.loader.deps.equals(deps)) {
      cached.retain();
      return cached;
    }
    final Loader loader = new Loader(files, stamps, deps);
    CACHE.put(keys, loader);
    if(cached != null) cached.invalidate();
    return loader;
  }

  /**
   * Invalidates all cache entries with files in the specified directory.
   * @param dir directory
   */
  static synchronized void invalidate(final IOFile dir) {
    CACHE.values().removeIf(loader -> {
      if(!Checks.any(loader.files, dir::contains)) return false;
      loader.invalidate();
      return true;
    });
  }

  /** Class loader that falls back to the loaders of package dependencies. */
  private static final class PkgClassLoader extends URLClassLoader {
    static {
      registerAsParallelCapable();
    }

    /** Loaders of the packages this package depends on. */
    private final List<Loader> deps;

    /**
     * Constructor.
     * @param urls URLs
     * @param deps loaders of the packages this package depends on
     */
    private PkgClassLoader(final URL[] urls, final List<Loader> deps) {
      super(urls, LOADER);
      this.deps = deps;
      // open all files: temporary files may be deleted by the operating system
      super.findResource(Prop.NAME);
    }

    @Override
    protected Class<?> findClass(final String name) throws ClassNotFoundException {
      try {
        return super.findClass(name);
      } catch(final ClassNotFoundException ex) {
        for(final Loader dep : deps) {
          try {
            return dep.loader.loadClass(name);
          } catch(final ClassNotFoundException ignore) {
            // try next dependency
          }
        }
        throw ex;
      }
    }

    @Override
    public URL findResource(final String name) {
      final URL url = super.findResource(name);
      if(url != null) return url;
      for(final Loader dep : deps) {
        final URL u = dep.loader.findResource(name);
        if(u != null) return u;
      }
      return null;
    }

    @Override
    public Enumeration<URL> findResources(final String name) throws IOException {
      final ArrayList<URL> urls = Collections.list(super.findResources(name));
      for(final Loader dep : deps) urls.addAll(Collections.list(dep.loader.findResources(name)));
      return Collections.enumeration(urls);
    }
  }

  /** Cache entry. */
  static final class Loader {
    /** The class loader. */
    private final PkgClassLoader loader;
    /** Original files. */
    private final IOFile[] files;
    /** Directory with the copies of the files. */
    private final IOFile dir;
    /** Modification times and sizes of the files, collected at loader creation time. */
    private final long[] stamps;
    /** Number of references to this instance. */
    private final AtomicInteger refs = new AtomicInteger(1);
    /** Cached classes. */
    private final Map<String, Class<?>> classes = new ConcurrentHashMap<>();
    /** Whether we had to replace this instance due to file changes. */
    private volatile boolean stale;

    /**
     * Constructor.
     * @param files original files
     * @param stamps modification times and sizes of the files
     * @param deps loaders of the packages the module depends on
     * @throws IOException I/O exception
     */
    private Loader(final IOFile[] files, final long[] stamps, final List<Loader> deps)
        throws IOException {
      this.files = files;
      this.stamps = stamps;
      dir = new IOFile(Files.createTempDirectory(Prop.NAME + "-jars-"));
      try {
        final int fl = files.length;
        final URL[] urls = new URL[fl];
        for(int f = 0; f < fl; f++) {
          IOFile file = files[f];
          if(!file.isDir()) {
            file = new IOFile(dir, f + IO.JARSUFFIX);
            files[f].copyTo(file);
          }
          urls[f] = file.file().toURI().toURL();
        }
        loader = new PkgClassLoader(urls, deps);
      } catch(final IOException ex) {
        dir.delete();
        throw ex;
      }
    }

    /**
     * Caches and returns a reference to the specified class.
     * @param name fully qualified class name
     * @return reference, or {@code null} if the class is not found
     */
    Class<?> find(final String name) {
      final Class<?> cached = classes.get(name);
      if(cached != null) return cached;
      try {
        final Class<?> c = Class.forName(name, false, loader);
        classes.putIfAbsent(name, c);
        return c;
      } catch(final ClassNotFoundException ignore) {
        // class not found
        return null;
      }
    }

    /**
     * Checks if the specified class was defined by this loader.
     * @param clz class
     * @return result of check
     */
    boolean defines(final Class<?> clz) {
      return clz.getClassLoader() == loader;
    }

    /**
     * Adds a reference to this loader.
     */
    void retain() {
      refs.incrementAndGet();
    }

    /**
     * Releases this Loader after use, but keeps it cached.
     */
    void release() {
      if(refs.decrementAndGet() == 0 && stale) close();
    }

    /**
     * Adds the original files of this loader and its dependencies to the specified list.
     * @param list list of files
     */
    void files(final List<IOFile> list) {
      Collections.addAll(list, files);
      for(final Loader dep : loader.deps) dep.files(list);
    }

    /**
     * Invalidates this Loader.
     */
    private void invalidate() {
      stale = true;
      if(refs.get() == 0) close();
    }

    /**
     * Closes the class loader and deletes the copied files, ignoring any exceptions.
     */
    private void close() {
      try {
        loader.close();
      } catch(final IOException ex) {
        Util.stack(ex);
      }
      dir.delete();
      classes.clear();
    }
  }
}
