// AVIN Avant 4 fork: stand-in for the vehicle app's in-memory provider.
package io.github.seijikohara.femto.testfixtures

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import org.robolectric.Robolectric

/** Answers `call("get")` with [values], like the vehicle app's provider; everything else is unsupported. */
class FakeVehicleProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(
        method: String,
        arg: String?,
        extras: Bundle?,
    ): Bundle? = if (method == "get") Bundle(values) else null

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        const val AUTHORITY = "com.avin.avant4.car.vehicle"

        @Volatile
        private var values = Bundle()

        /** Registers the provider and publishes [ints] and [modem]; absent values stay out of the bundle. */
        fun install(
            ints: Map<String, Int>,
            modem: String? = null,
        ) {
            values =
                Bundle().apply {
                    ints.forEach { (key, value) -> putInt(key, value) }
                    modem?.let { putString("modem", it) }
                }
            Robolectric.setupContentProvider(FakeVehicleProvider::class.java, AUTHORITY)
        }
    }
}
