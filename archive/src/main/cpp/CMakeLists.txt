# Reed's comic archive reader (Step 49): libarchive (BSD-2) with liblzma (0BSD, for 7-Zip) and bzip2 (bzip2 licence),
# read side only, plus a small JNI wrapper. Runs only in the ":archive" helper process (ArchiveService).
cmake_minimum_required(VERSION 3.22.1)
project(reedarchive C)

set(TP ${CMAKE_CURRENT_SOURCE_DIR}/third_party)
set(COMMON_FLAGS -O2 -ffunction-sections -fdata-sections -fvisibility=hidden -w)

# --- liblzma: decoders only -------------------------------------------------------------------------------------------
set(LZ ${TP}/liblzma/src/liblzma)
add_library(lzma STATIC
    ${LZ}/check/check.c ${LZ}/check/crc32_fast.c ${LZ}/check/crc64_fast.c ${LZ}/check/sha256.c
    ${LZ}/common/common.c ${LZ}/common/block_util.c ${LZ}/common/easy_preset.c ${LZ}/common/filter_common.c
    ${LZ}/common/filter_decoder.c ${LZ}/common/filter_flags_decoder.c ${LZ}/common/hardware_physmem.c
    ${LZ}/common/index.c ${LZ}/common/stream_flags_common.c ${LZ}/common/string_conversion.c ${LZ}/common/vli_size.c
    ${LZ}/common/vli_decoder.c ${LZ}/common/alone_decoder.c ${LZ}/common/auto_decoder.c ${LZ}/common/block_decoder.c
    ${LZ}/common/block_header_decoder.c ${LZ}/common/easy_decoder_memusage.c ${LZ}/common/filter_buffer_decoder.c
    ${LZ}/common/index_decoder.c ${LZ}/common/index_hash.c ${LZ}/common/stream_buffer_decoder.c
    ${LZ}/common/stream_decoder.c ${LZ}/common/stream_flags_decoder.c ${LZ}/common/block_buffer_decoder.c
    ${LZ}/common/file_info.c
    ${LZ}/delta/delta_common.c ${LZ}/delta/delta_decoder.c
    ${LZ}/lz/lz_decoder.c
    ${LZ}/lzma/lzma_decoder.c ${LZ}/lzma/lzma2_decoder.c
    ${LZ}/simple/simple_coder.c ${LZ}/simple/simple_decoder.c ${LZ}/simple/x86.c ${LZ}/simple/arm.c
    ${LZ}/simple/armthumb.c ${LZ}/simple/arm64.c ${LZ}/simple/powerpc.c ${LZ}/simple/ia64.c ${LZ}/simple/sparc.c
    ${LZ}/simple/riscv.c
)
target_include_directories(lzma PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/config/lzma ${TP}/liblzma/src/common ${LZ}/api ${LZ}/common
    ${LZ}/check ${LZ}/delta ${LZ}/lz ${LZ}/lzma ${LZ}/rangecoder ${LZ}/simple)
target_compile_definitions(lzma PRIVATE HAVE_CONFIG_H=1 LZMA_API_STATIC)
target_compile_options(lzma PRIVATE ${COMMON_FLAGS})

# --- bzip2 ------------------------------------------------------------------------------------------------------------
set(BZ ${TP}/bzip2)
add_library(bz2 STATIC ${BZ}/blocksort.c ${BZ}/huffman.c ${BZ}/crctable.c ${BZ}/randtable.c ${BZ}/compress.c
    ${BZ}/decompress.c ${BZ}/bzlib.c)
target_compile_definitions(bz2 PRIVATE BZ_NO_STDIO)
target_compile_options(bz2 PRIVATE ${COMMON_FLAGS})

# --- libarchive: the readers Reed registers (RAR, RAR5, 7-Zip, tar) and what they use ---------------------------------
set(LA ${TP}/libarchive/libarchive)
add_library(archive STATIC
    ${LA}/archive_acl.c ${LA}/archive_crc32.c ${LA}/archive_blake2s_ref.c ${LA}/archive_blake2sp_ref.c ${LA}/archive_check_magic.c
    ${LA}/archive_cryptor.c ${LA}/archive_digest.c ${LA}/archive_entry.c ${LA}/archive_entry_sparse.c
    ${LA}/archive_entry_stat.c ${LA}/archive_entry_strmode.c ${LA}/archive_entry_xattr.c ${LA}/archive_entry_copy_stat.c
    ${LA}/archive_hmac.c ${LA}/archive_options.c ${LA}/archive_pack_dev.c ${LA}/archive_ppmd7.c ${LA}/archive_ppmd8.c
    ${LA}/archive_random.c ${LA}/archive_rb.c ${LA}/archive_read.c ${LA}/archive_read_add_passphrase.c
    ${LA}/archive_read_open_filename.c ${LA}/archive_read_open_fd.c ${LA}/archive_read_set_options.c
    ${LA}/archive_read_support_filter_none.c
    ${LA}/archive_read_support_format_7zip.c ${LA}/archive_read_support_format_rar.c
    ${LA}/archive_read_support_format_rar5.c ${LA}/archive_read_support_format_tar.c
    ${LA}/archive_string.c ${LA}/archive_string_sprintf.c ${LA}/archive_time.c ${LA}/archive_util.c
    ${LA}/archive_virtual.c ${LA}/archive_version_details.c ${LA}/archive_parse_date.c ${LA}/archive_pathmatch.c
)
target_include_directories(archive PUBLIC ${LA}
    PRIVATE ${TP}/libarchive/contrib/android/config ${TP}/libarchive/contrib/android/include ${LZ}/api ${BZ})
target_compile_definitions(archive PRIVATE PLATFORM_CONFIG_H="android.h" HAVE_LZMA_H=1 HAVE_LIBLZMA=1 LZMA_API_STATIC
    HAVE_BZLIB_H=1 HAVE_LIBBZ2=1 HAVE_ZLIB_H=1 HAVE_LIBZ=1 LIBARCHIVE_STATIC)
target_compile_options(archive PRIVATE ${COMMON_FLAGS})

# --- Reed's JNI wrapper ------------------------------------------------------------------------------------------------
add_library(reedarchive SHARED reed_archive_jni.c)
target_compile_options(reedarchive PRIVATE -O2 -Wall -fvisibility=hidden)
target_link_libraries(reedarchive archive lzma bz2 z log)
target_link_options(reedarchive PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384 -Wl,--exclude-libs,ALL -s)
