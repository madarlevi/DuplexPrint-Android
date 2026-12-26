/*
 * Part of the LibreOffice project's Android binding, reduced to what converting a document needs.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package org.libreoffice.kit;

import java.nio.ByteBuffer;

public final class Office {
    /** Read by the native code. */
    private final ByteBuffer handle;

    public Office(ByteBuffer handle) { this.handle = handle; }

    public native String getError();

    private native ByteBuffer documentLoadNative(String url);

    /** Null if the document cannot be opened; {@link #getError} tells why. */
    public Document documentLoad(String url) {
        ByteBuffer document = documentLoadNative(url);
        return document == null ? null : new Document(document);
    }
}
