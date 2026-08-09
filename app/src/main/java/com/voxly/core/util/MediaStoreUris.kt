package com.voxly.core.util

import android.net.Uri

/**
 * MediaStore album-art content provider URI.
 *
 * Single shared constant — previously declared in 5+ places (CoverUriProvider
 * declared it twice in one file under two names). Lazy so it is parsed once.
 */
val MEDIA_STORE_ALBUM_ART_URI: Uri by lazy { Uri.parse("content://media/external/audio/albumart") }
