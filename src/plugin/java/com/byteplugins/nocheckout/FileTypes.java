package com.byteplugins.nocheckout;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.PlainTextFileType;

/** How a file that is not on disk is shown. */
final class FileTypes {
    private FileTypes() {
    }

    /** Rider's backend fails on a scene that is not a file, so those are shown as plain text. */
    static FileType of(String name) {
        FileType t = FileTypeManager.getInstance().getFileTypeByFileName(name);
        return t.equals(FileTypeManager.getInstance().getFileTypeByFileName("x.unity")) ? PlainTextFileType.INSTANCE : t;
    }
}
