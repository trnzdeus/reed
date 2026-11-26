package com.trnzdeus.reed.archive

/**
 * An entry's name inside a comic archive, tidied before any check (fix step after the comics timing session, 25 Nov
 * 2026). Archivers write the same file in different ways: `tar -cf x.cbt .` stores "./Part 1/page1.png", Windows tools
 * "Part 1\page1.png", some zips "Part 1//page1.png". Every format (zip, RAR, 7z, tar) and every check (junk, hidden,
 * natural order, ComicInfo.xml) uses [clean], so all of these are the same page. Pure Kotlin: tested on the Mac.
 */
object EntryName {

    /** "\" → "/", "//" → "/", "./" at the start and "." folders anywhere dropped: ".\Part 1//./p1.png" → "Part 1/p1.png". */
    fun clean(name: String): String = parts(name).joinToString("/")

    /** [name]'s folder and file names after [clean]. */
    fun parts(name: String): List<String> = name.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }

    /** Hidden = one of its folder or file names starts with "." ("." itself isn't a name; ".." never gets this far). */
    fun isHidden(name: String): Boolean = parts(name).any { it.startsWith(".") }

    /** The file's own name: "./Part 1/ComicInfo.xml" → "ComicInfo.xml". */
    fun fileName(name: String): String = parts(name).lastOrNull().orEmpty()
}
