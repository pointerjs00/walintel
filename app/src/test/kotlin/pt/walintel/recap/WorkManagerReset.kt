package pt.walintel.recap

import androidx.work.impl.WorkManagerImpl
import androidx.work.testing.WorkManagerTestInitHelper
import org.robolectric.util.ReflectionHelpers

/**
 * Closes WorkManager's database and forgets its instance. WorkManager keeps it in static fields,
 * which Robolectric shares between tests: without this, the next test would get this test's one.
 */
fun resetWorkManager() {
    WorkManagerTestInitHelper.closeWorkDatabase()
    for (field in listOf("sDelegatedInstance", "sDefaultInstance")) {
        ReflectionHelpers.setStaticField(WorkManagerImpl::class.java, field, null)
    }
}
