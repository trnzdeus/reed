/*
 * Reed's bridge to libarchive (Step 49). Only the ":archive" helper process loads it (ArchiveService): a crash or a
 * hang in here ends that process, never Reed itself.
 *
 * One handle = one archive opened by its path, read front to back: next() → the entry's name, size and kind → read()
 * its bytes in chunks → next()… Names and error texts come back as raw bytes (an archive's names needn't be valid
 * UTF-8, and JNI's NewStringUTF would abort on bad bytes); Kotlin decodes them.
 */
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include "archive.h"
#include "archive_entry.h"

typedef struct {
    struct archive *a;
    struct archive_entry *entry;
} Handle;

#define FN(name) Java_com_trnzdeus_reed_archive_NativeArchive_##name

static jbyteArray bytes_of(JNIEnv *env, const char *s) {
    if (s == NULL) return NULL;
    jsize n = (jsize) strlen(s);
    jbyteArray out = (*env)->NewByteArray(env, n);
    if (out != NULL) (*env)->SetByteArrayRegion(env, out, 0, n, (const jbyte *) s);
    return out;
}

/* Opens [path] for reading RAR (4 and 5), 7-Zip and tar only. status[0] = libarchive's result (0 = OK). */
JNIEXPORT jlong JNICALL FN(open)(JNIEnv *env, jclass cls, jstring path, jintArray status) {
    Handle *h = calloc(1, sizeof(Handle));
    if (h == NULL) return 0;
    h->a = archive_read_new();
    archive_read_support_format_rar(h->a);
    archive_read_support_format_rar5(h->a);
    archive_read_support_format_7zip(h->a);
    archive_read_support_format_tar(h->a);
    archive_read_support_filter_none(h->a);
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    int r = archive_read_open_filename(h->a, p, 64 * 1024);
    (*env)->ReleaseStringUTFChars(env, path, p);
    jint s = r;
    (*env)->SetIntArrayRegion(env, status, 0, 1, &s);
    return (jlong) (intptr_t) h;
}

/* The next entry: libarchive's result (0 OK, -20 warning, 1 end, -25 / -30 error). */
JNIEXPORT jint JNICALL FN(next)(JNIEnv *env, jclass cls, jlong handle) {
    Handle *h = (Handle *) (intptr_t) handle;
    int r = archive_read_next_header(h->a, &h->entry);
    if (r != ARCHIVE_OK && r != ARCHIVE_WARN) h->entry = NULL;
    return r;
}

JNIEXPORT jbyteArray JNICALL FN(entryName)(JNIEnv *env, jclass cls, jlong handle) {
    Handle *h = (Handle *) (intptr_t) handle;
    if (h->entry == NULL) return NULL;
    const char *name = archive_entry_pathname_utf8(h->entry);
    if (name == NULL) name = archive_entry_pathname(h->entry);
    return bytes_of(env, name);
}

/* The entry's unpacked size from its header, or -1 when the header doesn't say. */
JNIEXPORT jlong JNICALL FN(entrySize)(JNIEnv *env, jclass cls, jlong handle) {
    Handle *h = (Handle *) (intptr_t) handle;
    if (h->entry == NULL || !archive_entry_size_is_set(h->entry)) return -1;
    return (jlong) archive_entry_size(h->entry);
}

/* 0 = a plain file, 1 = a folder, 2 = anything else (a symbolic or hard link, a device…), never read. */
JNIEXPORT jint JNICALL FN(entryKind)(JNIEnv *env, jclass cls, jlong handle) {
    Handle *h = (Handle *) (intptr_t) handle;
    if (h->entry == NULL) return 2;
    if (archive_entry_hardlink(h->entry) != NULL || archive_entry_symlink(h->entry) != NULL) return 2;
    mode_t type = archive_entry_filetype(h->entry);
    if (type == AE_IFREG) return 0;
    if (type == AE_IFDIR) return 1;
    return 2;
}

JNIEXPORT jboolean JNICALL FN(entryEncrypted)(JNIEnv *env, jclass cls, jlong handle) {
    Handle *h = (Handle *) (intptr_t) handle;
    return h->entry != NULL && archive_entry_is_encrypted(h->entry) ? JNI_TRUE : JNI_FALSE;
}

/* 1 = the archive has encrypted entries (or encrypted headers), 0 = no, negative = can't tell yet. */
JNIEXPORT jint JNICALL FN(hasEncrypted)(JNIEnv *env, jclass cls, jlong handle) {
    Handle *h = (Handle *) (intptr_t) handle;
    return archive_read_has_encrypted_entries(h->a);
}

/* Up to buf.length bytes of the current entry into buf: the count, 0 at its end, negative on an error. */
JNIEXPORT jint JNICALL FN(read)(JNIEnv *env, jclass cls, jlong handle, jbyteArray buf) {
    Handle *h = (Handle *) (intptr_t) handle;
    jsize len = (*env)->GetArrayLength(env, buf);
    jbyte *data = (*env)->GetByteArrayElements(env, buf, NULL);
    if (data == NULL) return -30;
    la_ssize_t n = archive_read_data(h->a, data, (size_t) len);
    (*env)->ReleaseByteArrayElements(env, buf, data, n > 0 ? 0 : JNI_ABORT);
    return (jint) n;
}

JNIEXPORT jbyteArray JNICALL FN(error)(JNIEnv *env, jclass cls, jlong handle) {
    Handle *h = (Handle *) (intptr_t) handle;
    return bytes_of(env, archive_error_string(h->a));
}

/* libarchive's format code (ARCHIVE_FORMAT_RAR, _RAR_V5, _7ZIP, _TAR…), known after the first entry. */
JNIEXPORT jint JNICALL FN(format)(JNIEnv *env, jclass cls, jlong handle) {
    Handle *h = (Handle *) (intptr_t) handle;
    return archive_format(h->a);
}

JNIEXPORT jstring JNICALL FN(version)(JNIEnv *env, jclass cls) {
    return (*env)->NewStringUTF(env, archive_version_details());
}

JNIEXPORT void JNICALL FN(close)(JNIEnv *env, jclass cls, jlong handle) {
    Handle *h = (Handle *) (intptr_t) handle;
    if (h == NULL) return;
    archive_read_free(h->a);
    free(h);
}

/* bzip2 built without stdio (BZ_NO_STDIO) asks its user for this: an internal error means a bug or a broken stream;
 * end the helper process (the import then says the file looks damaged). */
void bz_internal_error(int errcode) {
    abort();
}
