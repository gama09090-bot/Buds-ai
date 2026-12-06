package com.example.budsai

import android.bluetooth.BluetoothClass
import com.example.budsai.core.bluetooth.BluetoothManager
import com.example.budsai.core.bluetooth.EarbudBondStatus
import com.example.budsai.core.bluetooth.EarbudDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsAiBluetoothManagerTest {

    @Test
    fun `isAudioDeviceClass identifies earbuds by BluetoothClass and name hints`() {
        assertTrue(
            BluetoothManager.isAudioDeviceClass(
                majorClass = BluetoothClass.Device.Major.AUDIO_VIDEO,
                deviceClass = BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
                deviceName = "Generic Device"
            )
        )
        assertTrue(
            BluetoothManager.isAudioDeviceClass(
                majorClass = -1,
                deviceClass = -1,
                deviceName = "OnePlus Buds 3"
            )
        )
        assertTrue(
            BluetoothManager.isAudioDeviceClass(
                majorClass = -1,
                deviceClass = -1,
                deviceName = "boAt Airdopes 141"
            )
        )
        assertFalse(
            BluetoothManager.isAudioDeviceClass(
                majorClass = BluetoothClass.Device.Major.COMPUTER,
                deviceClass = -1,
                deviceName = "Office Printer"
            )
        )
    }

    @Test
    fun `sortDiscovered deduplicates addresses and prioritizes audio devices by signal strength`() {
        val list = listOf(
            EarbudDeviceInfo("AA:BB:CC:01", "Smart TV", EarbudBondStatus.NONE, false, isLikelyAudioDevice = false, rssi = -40),
            EarbudDeviceInfo("AA:BB:CC:02", "Galaxy Buds FE", EarbudBondStatus.NONE, false, isLikelyAudioDevice = true, rssi = -68),
            EarbudDeviceInfo("AA:BB:CC:03", "Sony WF-1000XM5", EarbudBondStatus.NONE, false, isLikelyAudioDevice = true, rssi = -52),
            EarbudDeviceInfo("AA:BB:CC:03", "Sony WF-1000XM5", EarbudBondStatus.NONE, false, isLikelyAudioDevice = true, rssi = -55)
        )

        val sorted = BluetoothManager.sortDiscovered(list)
        assertEquals(3, sorted.size)
        assertEquals("Sony WF-1000XM5", sorted[0].name)
        assertEquals("Galaxy Buds FE", sorted[1].name)
        assertEquals("Smart TV", sorted[2].name)
    }
}
