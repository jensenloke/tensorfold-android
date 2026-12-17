package com.thinkoff.tensorfold;

import android.content.*;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Write-only Android shell provisioning. Only the fixed file may be opened and never for reading. */
public final class TermuxLink extends ContentProvider {
    private static File file(Context ctx) { return new File(ctx.getNoBackupFilesDir(),"phone.key"); }

    static String load(Context ctx) throws IOException {
        File target = file(ctx);
        if (target.length() < 64 || target.length() > 66) throw new IOException("Phone setup required.");
        String key = new String(Files.readAllBytes(target.toPath()),StandardCharsets.US_ASCII).trim();
        if (!key.matches("[0-9a-f]{64}")) throw new IOException("Phone setup required.");
        return key;
    }

    @Override public boolean onCreate() { return true; }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        if (Binder.getCallingUid() != 2000 || !"w".equals(mode) ||
                !"content://org.ompmobile.voice.setup/key".equals(uri.toString()))
            throw new SecurityException("Only Android shell can provision OMP Voice.");
        return ParcelFileDescriptor.open(file(getContext()), ParcelFileDescriptor.MODE_CREATE |
                ParcelFileDescriptor.MODE_WRITE_ONLY | ParcelFileDescriptor.MODE_TRUNCATE);
    }
    @Override public String getType(Uri u) { return null; }
    @Override public android.database.Cursor query(Uri u,String[] p,String s,String[] a,String o) { throw new UnsupportedOperationException(); }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v,String s,String[] a) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u,String s,String[] a) { throw new UnsupportedOperationException(); }
}
