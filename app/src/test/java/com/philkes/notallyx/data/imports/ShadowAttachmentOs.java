package com.philkes.notallyx.data.imports;

import static org.robolectric.util.reflector.Reflector.reflector;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

/** Runs the attachment import's atomic rename and directory sync on the host filesystem. */
@Implements(Os.class)
public class ShadowAttachmentOs {
    private record DirectoryHandle(Path path, FileChannel channel) {}

    private static final Map<FileDescriptor, DirectoryHandle> directories = new ConcurrentHashMap<>();

    @Implementation
    protected static FileDescriptor open(String path, int flags, int mode)
            throws IOException, ErrnoException {
        if (path != null && flags == OsConstants.O_RDONLY && Files.isDirectory(Path.of(path))) {
            // ShadowLinux.open uses RandomAccessFile, which cannot open directories.
            Path directory = Path.of(path);
            FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ);
            FileDescriptor fd = new FileDescriptor();
            directories.put(fd, new DirectoryHandle(directory, channel));
            return fd;
        }
        return reflector(RealOs.class).open(path, flags, mode);
    }

    @Implementation
    protected static StructStat fstat(FileDescriptor fd) throws ErrnoException {
        DirectoryHandle directory = directories.get(fd);
        return directory == null
                ? reflector(RealOs.class).fstat(fd)
                : Os.stat(directory.path().toString());
    }

    @Implementation
    protected static void fsync(FileDescriptor fd) throws IOException, ErrnoException {
        DirectoryHandle directory = directories.get(fd);
        if (directory == null) {
            reflector(RealOs.class).fsync(fd);
        } else {
            directory.channel().force(true);
        }
    }

    @Implementation
    protected static void close(FileDescriptor fd) throws IOException, ErrnoException {
        DirectoryHandle directory = directories.remove(fd);
        if (directory == null) {
            reflector(RealOs.class).close(fd);
        } else {
            directory.channel().close();
        }
    }

    @Implementation
    protected static void rename(String oldPath, String newPath) throws IOException {
        Files.move(Path.of(oldPath), Path.of(newPath), StandardCopyOption.ATOMIC_MOVE);
    }

    @ForType(Os.class)
    interface RealOs {
        @Direct
        @Static
        FileDescriptor open(String path, int flags, int mode) throws ErrnoException;

        @Direct
        @Static
        StructStat fstat(FileDescriptor fd) throws ErrnoException;

        @Direct
        @Static
        void fsync(FileDescriptor fd) throws ErrnoException;

        @Direct
        @Static
        void close(FileDescriptor fd) throws ErrnoException;
    }
}
