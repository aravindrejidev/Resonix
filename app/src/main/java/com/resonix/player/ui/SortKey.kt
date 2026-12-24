package com.resonix.player.ui

/**
 * How the songs inside a folder are ordered on Home (and in the queue made from that folder).
 *
 * The declaration order is the order of the list in the Sort window. The names are what is saved in
 * the settings, so an existing name must never be renamed (TITLE, ARTIST, DATE_ADDED and DURATION
 * were the four choices before; they keep their meaning).
 */
enum class SortKey(val label: String, val hint: String? = null) {
    TRACK_NUMBER("Track #", "Songs without a track number go last"),
    DISC_TRACK("Disc and track #", "Songs without a track number go last"),
    TITLE("Title"),
    FILE_NAME("File name"),
    PATH("Path", "Folder and file name"),
    ARTIST("Artist"),
    ALBUM("Album"),
    YEAR("Year", "Songs without a year go last"),
    YEAR_ALBUM("Year / album", "Songs without a year go last"),
    ADDED_TO_LIBRARY("Date added to library", "When Resonix first found the file"),
    DATE_ADDED("Date added / modified", "File system date and time"),
    DURATION("Length"),
}
