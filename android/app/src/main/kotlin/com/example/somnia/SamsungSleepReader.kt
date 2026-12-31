package com.example.somnia

import android.app.Activity
import com.samsung.android.sdk.health.data.HealthDataService
import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.data.entries.SleepSession
import com.samsung.android.sdk.health.data.device.DeviceGroup
import com.samsung.android.sdk.health.data.error.ResolvablePlatformException
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import com.samsung.android.sdk.health.data.request.LocalTimeFilter
import com.samsung.android.sdk.health.data.request.ReadSourceFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class SamsungSleepReader(private val activity: Activity) {

    private val permissions = setOf(Permission.of(DataTypes.SLEEP, AccessType.READ))

    private fun store(): HealthDataStore = HealthDataService.getStore(activity.applicationContext)

    suspend fun requestPermission(): Boolean {
        return try {
            val store = store()
            val granted = store.getGrantedPermissions(permissions)
            if (granted.containsAll(permissions)) {
                true
            } else {
                store.requestPermissions(permissions, activity).containsAll(permissions)
            }
        } catch (error: ResolvablePlatformException) {
            if (error.hasResolution) error.resolve(activity)
            false
        }
    }

    suspend fun readStages(startMillis: Long, endMillis: Long): List<Map<String, Any>> =
        withContext(Dispatchers.IO) {
            val zone = ZoneId.systemDefault()
            val filter = LocalTimeFilter.of(
                LocalDateTime.ofInstant(Instant.ofEpochMilli(startMillis), zone),
                LocalDateTime.ofInstant(Instant.ofEpochMilli(endMillis), zone),
            )
            val request = DataTypes.SLEEP.readDataRequestBuilder
                .setLocalTimeFilter(filter)
                .setSourceFilter(ReadSourceFilter.fromDeviceType(DeviceGroup.WATCH))
                .build()
            val rows = mutableListOf<Map<String, Any>>()
            for (point in store().readData(request).dataList) {
                val sessions: List<SleepSession> =
                    point.getValue(DataType.SleepType.SESSIONS) ?: emptyList()
                for (session in sessions) {
                    for (stage in session.stages ?: emptyList()) {
                        rows.add(
                            mapOf(
                                "start" to stage.startTime.toEpochMilli(),
                                "end" to stage.endTime.toEpochMilli(),
                                "stage" to stage.stage.name,
                            )
                        )
                    }
                }
            }
            rows
        }
}