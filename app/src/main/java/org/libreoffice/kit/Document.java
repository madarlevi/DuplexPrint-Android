/*
 * Part of the LibreOffice project's Android binding, reduced to what converting a document needs.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package org.libreoffice.kit;

import java.nio.ByteBuffer;

public final class Document {
    /** Read by the native code. */
    private final ByteBuffer handle;

    Document(ByteBuffer handle) { this.handle = handle; }

    public native int saveAs(String url, String format, String options);
}
