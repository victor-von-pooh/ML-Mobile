package io.github.victor_von_pooh.mlmobile.e2e;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * StudioE2ETest が, 一括の写真を開くときにアプリを待たせるための ContentProvider (androidTest だけに置く).
 *
 * アプリは写真を開くとき (PhotoReader.prepare) に Uri を開く. その最初の 1 回を, テストが許すまで待たせる.
 * アプリは「2 枚目を推論しています」のように, 何枚目かを表示してから写真を開くので, 待たせている間は表示が変わらず, ML-Studio への要求も出ない.
 * 時刻に頼らず, 一括の途中の状態を決まった順序で作れる (アプリの本体のコードには何も足さない).
 *
 * Java で書く. 手元のエミュレータ (API 35) で Kotlin で書いたところ, このクラスの `call` が NoClassDefFoundError
 * (kotlin.jvm.internal.Intrinsics が見つからない) で落ちた. 落ちたプロセスはテストを実行しているプロセスとは別の pid だった.
 * 操作は `call` で受ける (別のプロセスで動いても使える).
 *   put (arg: 名前, extras "data": 写真のバイト列)  写真を登録する
 *   hold (arg: 名前)    その写真の最初の open を, release か reset まで待たせる
 *   release (arg: 名前)  待たせるのをやめる
 *   reset               登録と待たせる指定を全て消し, 待っている open を全て失敗させる
 * 写真の Uri は `content://AUTHORITY/名前`. 待ちには上限 (HOLD_LIMIT_SECONDS) があり, 超えると open は失敗する
 * (テストが失敗しても, アプリが待ち続けて残らないため).
 */
public class GatedPhotoProvider extends ContentProvider {
    private static final long HOLD_LIMIT_SECONDS = 150L;

    private final Object lock = new Object();
    private final Map<String, byte[]> photos = new HashMap<>();
    private final Set<String> held = new HashSet<>();
    private int generation = 0;

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        synchronized (lock) {
            switch (method) {
                case "put":
                    photos.put(arg, extras.getByteArray("data"));
                    break;
                case "hold":
                    held.add(arg);
                    break;
                case "release":
                    held.remove(arg);
                    break;
                case "reset":
                    photos.clear();
                    held.clear();
                    generation++;
                    break;
                default:
                    return null;
            }
            lock.notifyAll();
        }
        return Bundle.EMPTY;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null) throw new FileNotFoundException("名前がありません: " + uri);
        final byte[] data;
        synchronized (lock) {
            int start = generation;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(HOLD_LIMIT_SECONDS);
            // 待たせるのは最初の open だけ (アプリは 1 枚を大きさ, 向き, 画素の順に 3 回開く).
            // 最初の open は release を受けるまで戻らない. release の後の open は待たない
            while (held.contains(name) && generation == start) {
                long rest = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (rest <= 0) throw new FileNotFoundException("待ちの上限を超えました: " + name);
                try {
                    lock.wait(rest);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new FileNotFoundException("待ちが中断されました: " + name);
                }
            }
            if (generation != start) throw new FileNotFoundException("リセットされました: " + name);
            data = photos.get(name);
        }
        if (data == null) throw new FileNotFoundException("登録されていません: " + name);
        try {
            final ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createReliablePipe();
            new Thread(() -> {
                try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                    out.write(data);
                } catch (IOException ignored) {
                    // 読む側が途中で閉じた (大きさだけを読むとき)
                }
            }).start();
            return pipe[0];
        } catch (IOException e) {
            throw new FileNotFoundException("パイプを作れません: " + e.getMessage());
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
