/*
 * Part of the LibreOffice project's Android binding, reduced to what converting a document needs.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package org.libreoffice.kit;

import android.content.res.AssetManager;

import java.nio.ByteBuffer;

/** The native library looks these methods up by name: neither the package nor the signatures may change. */
public final class LibreOfficeKit {
    private LibreOfficeKit() { }

    public static native boolean initializeNative(String dataDir, String cacheDir, String apkFile, AssetManager assets);

    public static native ByteBuffer getLibreOfficeKitHandle();

    public static native void putenv(String string);

    static {
        for (String name : new String[] {
            "nspr4", "plds4", "plc4", "nssutil3", "freebl3", "sqlite3", "softokn3", "nss3", "nssckbi", "nssdbm3", "smime3", "ssl3",
            "c++_shared", "lo-native-code",
        }) System.loadLibrary(name);
    }
}
