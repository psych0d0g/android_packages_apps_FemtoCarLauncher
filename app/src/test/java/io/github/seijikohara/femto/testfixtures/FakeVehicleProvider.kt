// AVIN Avant 4 fork: stand-in for the head unit vehicle app's in-memory provider.
package io.github.seijikohara.femto.testfixtures

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import org.robolectric.Robolectric

/** Answers `call("get")` with the installed values, as the vehicle app's provider does; nothing else is supported. */
internal class FakeVehicleProvider : ContentProvider() {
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
        private const val AUTHORITY = "com.avin.avant4.car.vehicle"

        @Volatile
        private var values = Bundle()

        /** Register the provider and publish [supplyMv] and [modem]; a null value stays out of the bundle. */
        fun install(
            supplyMv: Int? = null,
            modem: String? = null,
        ) {
            values =
                Bundle().apply {
                    supplyMv?.let { putInt("supply_mv", it) }
                    modem?.let { putString("modem", it) }
                }
            Robolectric.setupContentProvider(FakeVehicleProvider::class.java, AUTHORITY)
        }
    }
}
