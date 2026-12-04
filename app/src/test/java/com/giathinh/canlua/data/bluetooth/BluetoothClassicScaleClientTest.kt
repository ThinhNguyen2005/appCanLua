package com.giathinh.canlua.data.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import com.giathinh.canlua.R
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@OptIn(ExperimentalCoroutinesApi::class)
class BluetoothClassicScaleClientTest {

    private val device = PairedScaleDevice(name = "Cân Test", address = "00:11:22:33:44:55")

    private fun createMocks(
        permissionGranted: Boolean = true,
        bluetoothEnabled: Boolean = true
    ): ClientMocks {
        val context = mockk<Context>(relaxed = true)
        val bluetoothManager = mockk<BluetoothManager>(relaxed = true)
        val adapter = mockk<BluetoothAdapter>(relaxed = true)
        val remoteDevice = mockk<BluetoothDevice>(relaxed = true)
        val socket = mockk<BluetoothSocket>(relaxed = true)

        val permissionState = if (permissionGranted) {
            PackageManager.PERMISSION_GRANTED
        } else {
            PackageManager.PERMISSION_DENIED
        }
        every { context.checkPermission(any(), any(), any()) } returns permissionState
        every { context.getSystemService(Context.BLUETOOTH_SERVICE) } returns bluetoothManager
        every { bluetoothManager.adapter } returns adapter
        every { adapter.isEnabled } returns bluetoothEnabled
        every { adapter.getRemoteDevice(device.address) } returns remoteDevice
        every { remoteDevice.address } returns device.address
        every { remoteDevice.createRfcommSocketToServiceRecord(BluetoothClassicScaleClient.SPP_UUID) } returns socket

        return ClientMocks(context, socket)
    }

    @Test
    fun `disconnect during blocking socket connect closes socket immediately on ioDispatcher`() {
        val executor = Executors.newFixedThreadPool(2)
        try {
            val ioDispatcher = executor.asCoroutineDispatcher()
            val mocks = createMocks()
            val client = BluetoothClassicScaleClient(mocks.context, GenericAsciiScaleParser(), ioDispatcher)

            val connectStarted = CountDownLatch(1)
            val socketClosed = CountDownLatch(1)
            val connectFinished = CountDownLatch(1)
            val closeThread = AtomicReference<Thread?>(null)
            val caughtError = AtomicReference<ScaleConnectionException?>(null)

            every { mocks.socket.connect() } answers {
                connectStarted.countDown()
                if (!socketClosed.await(2, TimeUnit.SECONDS)) {
                    throw AssertionError("Timed out waiting for disconnect() to close connecting socket")
                }
                throw IOException("Socket closed while connecting")
            }
            every { mocks.socket.close() } answers {
                closeThread.set(Thread.currentThread())
                socketClosed.countDown()
            }

            CoroutineScope(ioDispatcher).launch {
                try {
                    client.connect(device).collect()
                } catch (e: ScaleConnectionException) {
                    caughtError.set(e)
                } finally {
                    connectFinished.countDown()
                }
            }

            assertTrue(connectStarted.await(2, TimeUnit.SECONDS))
            val callerThread = Thread.currentThread()
            client.disconnect()

            assertTrue(socketClosed.await(2, TimeUnit.SECONDS))
            assertTrue(connectFinished.await(2, TimeUnit.SECONDS))
            assertNotEquals(callerThread, closeThread.get())
            assertEquals(R.string.scale_error_connection_failed, caughtError.get()?.messageResId)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `disconnect dispatches socket close to ioDispatcher instead of blocking caller thread`() {
        val testDispatcher = StandardTestDispatcher()
        val mocks = createMocks()
        val client = createClient(mocks, testDispatcher)
        val payload = "ST,GS,+  52.40kg\r\n"
        every { mocks.socket.inputStream } returns ByteArrayInputStream(payload.toByteArray(Charsets.US_ASCII))

        runTest(testDispatcher) {
            var disconnectedDuringCollect = false
            try {
                client.connect(device).collect {
                    if (!disconnectedDuringCollect) {
                        disconnectedDuringCollect = true
                        client.disconnect()
                        verify(exactly = 0) { mocks.socket.close() }
                    }
                }
            } catch (_: ScaleConnectionException) {
                // Expected EOF after payload ends
            }
            assertTrue(disconnectedDuringCollect)
            verify(atLeast = 1) { mocks.socket.close() }
        }
    }

    @Test
    fun `emitParsedLines discards oversized line prefix and parses subsequent valid lines`() {
        val testDispatcher = StandardTestDispatcher()
        val mocks = createMocks()
        val client = createClient(mocks, testDispatcher)
        val oversized = "ST,GS,+  52.40kg" + "0".repeat(300) + "\r\n"
        val streamData = "ST,GS,+  11.10kg\r\n" + oversized + "ST,GS,+  48.50kg\n"
        every { mocks.socket.inputStream } returns ByteArrayInputStream(streamData.toByteArray(Charsets.US_ASCII))

        runTest(testDispatcher) {
            val emitted = mutableListOf<ScaleReading>()
            var eofException: ScaleConnectionException? = null
            try {
                client.connect(device).collect { emitted.add(it) }
            } catch (e: ScaleConnectionException) {
                eofException = e
            }

            assertEquals(listOf(11.10, 48.50), emitted.map { it.weightKg })
            assertEquals(R.string.scale_error_connection_lost, eofException?.messageResId)
        }
    }

    @Test
    fun `connect throws ScaleConnectionException when permission denied or bluetooth disabled`() {
        val testDispatcher = StandardTestDispatcher()
        runTest(testDispatcher) {
            val deniedClient = createClient(createMocks(permissionGranted = false), testDispatcher)
            var deniedError: ScaleConnectionException? = null
            try {
                deniedClient.connect(device).collect()
            } catch (e: ScaleConnectionException) {
                deniedError = e
            }
            assertEquals(R.string.scale_error_permission_required, deniedError?.messageResId)

            val disabledClient = createClient(createMocks(bluetoothEnabled = false), testDispatcher)
            var disabledError: ScaleConnectionException? = null
            try {
                disabledClient.connect(device).collect()
            } catch (e: ScaleConnectionException) {
                disabledError = e
            }
            assertEquals(R.string.scale_error_bluetooth_disabled, disabledError?.messageResId)
        }
    }

    private fun createClient(mocks: ClientMocks, dispatcher: CoroutineDispatcher): BluetoothClassicScaleClient =
        BluetoothClassicScaleClient(mocks.context, GenericAsciiScaleParser(), dispatcher)

    private data class ClientMocks(
        val context: Context,
        val socket: BluetoothSocket
    )
}
