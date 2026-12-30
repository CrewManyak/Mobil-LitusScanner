package com.litusscanner.mobil;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Oyuncu "Raporu paylas" dediginde secilen uygulamaya yalnizca rapor dosyasini, salt okunur verir. */
public final class ReportProvider extends ContentProvider {
    static File file(Context c) { return new File(c.getCacheDir(), "litus-rapor.html"); }

    static Uri uri() { return Uri.parse("content://com.litusscanner.mobil.rapor/litus-rapor.html"); }

    private File checked(Uri u) throws FileNotFoundException {
        if (!uri().equals(u)) throw new FileNotFoundException();
        return file(getContext());
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri u) { return "text/html"; }

    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(checked(u), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri u, String[] projection, String selection, String[] args, String order) {
        try {
            File f = checked(u);
            MatrixCursor c = new MatrixCursor(new String[] { OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE });
            c.addRow(new Object[] { f.getName(), f.length() });
            return c;
        } catch (FileNotFoundException e) { return null; }
    }

    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
