# Optional JPEG 2000 decoder of PdfBox-Android; not shipped. Pages are copied, never decoded.
-dontwarn com.gemalto.jp2.**
# PdfBox creates its security handlers reflectively.
-keep class com.tom_roush.pdfbox.pdmodel.encryption.** { *; }
# The LibreOffice engine finds these by name.
-keep class org.libreoffice.kit.** { *; }
