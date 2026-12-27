/* SPDX-License-Identifier: Apache-2.0 */
package com.wireguard.android.backend;

import android.content.Context;
import android.net.ConnectivityManager;
import android.os.Build;

import com.wireguard.android.util.SharedLibraryLoader;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Blocks the given app IDs inside the tunnel. Needs Android 10. */
public final class Firewall {
    private static volatile Set<Integer> blocked = Collections.emptySet();
    private static ConnectivityManager connectivity;

    public static void update(final Context context, final Set<Integer> uids) {
        if (Build.VERSION.SDK_INT < 29) return;
        connectivity = context.getSystemService(ConnectivityManager.class);
        blocked = new HashSet<>(uids);
        SharedLibraryLoader.loadSharedLibrary(context, "wg-go");
        nativeSet(!uids.isEmpty());
    }

    /** Called from native code. Unknown owners are let through. */
    @SuppressWarnings("unused")
    private static boolean allow(final int protocol, final byte[] src, final int sport, final byte[] dst, final int dport) {
        try {
            return !blocked.contains(connectivity.getConnectionOwnerUid(protocol,
                    new InetSocketAddress(InetAddress.getByAddress(src), sport),
                    new InetSocketAddress(InetAddress.getByAddress(dst), dport)));
        } catch (final Exception e) {
            return true;
        }
    }

    private static native void nativeSet(boolean on);
}
