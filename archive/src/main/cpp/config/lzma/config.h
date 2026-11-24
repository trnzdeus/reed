/* Reed (Step 49): liblzma's settings for Android, decoding only (what libarchive's 7-Zip reader needs). Written by hand
 * instead of running XZ Utils' CMake, so only liblzma's own 0BSD files are in Reed (not XZ's GPL/LGPL tools and scripts). */
#define HAVE_STDBOOL_H 1
#define HAVE_STDINT_H 1
#define HAVE_INTTYPES_H 1
#define HAVE___BUILTIN_BSWAPXX 1
#define HAVE___BUILTIN_ASSUME_ALIGNED 1
#define HAVE_VISIBILITY 1
#define HAVE_CHECK_CRC32 1
#define HAVE_CHECK_CRC64 1
#define HAVE_CHECK_SHA256 1
#define HAVE_INTERNAL_SHA256 1
#define HAVE_DECODER_LZMA1 1
#define HAVE_DECODER_LZMA2 1
#define HAVE_DECODER_DELTA 1
#define HAVE_DECODER_X86 1
#define HAVE_DECODER_ARM 1
#define HAVE_DECODER_ARMTHUMB 1
#define HAVE_DECODER_ARM64 1
#define HAVE_DECODER_POWERPC 1
#define HAVE_DECODER_IA64 1
#define HAVE_DECODER_SPARC 1
#define HAVE_DECODER_RISCV 1
#define TUKLIB_SYMBOL_PREFIX lzma_
#if defined(__aarch64__) || defined(__x86_64__)
#define TUKLIB_FAST_UNALIGNED_ACCESS 1
#endif
#define SIZEOF_SIZE_T 8
#define MYTHREAD_POSIX 1
#define PACKAGE_NAME "XZ Utils"
#define PACKAGE_URL "https://tukaani.org/xz/"
