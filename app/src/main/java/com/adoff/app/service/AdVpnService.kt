package com.adoff.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.core.app.NotificationCompat
import com.adoff.app.MainActivity
import com.adoff.app.R
import com.adoff.app.data.Prefs
import com.adoff.app.dns.Blocklist
import com.adoff.app.dns.DnsPacket
import com.adoff.app.dns.DnsUtil
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger

class AdVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.adoff.app.action.START"
        const val ACTION_STOP = "com.adoff.app.action.STOP"

        @Volatile
        var isRunning: Boolean = false
            private set

        private const val TAG = "AdOffVpn"
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "adoff_vpn"
        private const val VPN_ADDRESS = "10.111.0.2"
        // DNS 服务器地址必须与 tun 自身地址不同，否则内核会把发往它的包当作本机流量，
        // 不会进入 tun，应用也就读不到 DNS 查询。
        private const val VPN_DNS = "10.111.0.1"
        private val UPSTREAM_DNS = listOf("223.5.5.5", "119.29.29.29")

        /** 关闭 VPN：stopService 无法销毁系统绑定的 VpnService，必须显式发送 ACTION_STOP。 */
        fun stop(context: Context) {
            val intent = Intent(context, AdVpnService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
                .onFailure {
                    runCatching {
                        context.stopService(Intent(context, AdVpnService::class.java))
                    }
                }
        }
    }

    private var tun: ParcelFileDescriptor? = null
    private var worker: Thread? = null
    private lateinit var prefs: Prefs
    private var blocklist: Blocklist? = null
    private val pendingBlocked = AtomicInteger(0)

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            return START_NOT_STICKY
        }

        if (!prefs.dnsEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (tun == null && !startVpn()) {
            prefs.dnsEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startVpn(): Boolean {
        blocklist = try {
            Blocklist.load(this)
        } catch (e: Exception) {
            Log.e(TAG, "加载域名列表失败", e)
            return false
        }

        val builder = Builder()
            .setSession(getString(R.string.vpn_session))
            .setMtu(1_500)
            .addAddress(VPN_ADDRESS, 32)
            .addDnsServer(VPN_DNS)
            .addRoute(VPN_DNS, 32)

        try {
            builder.addDisallowedApplication(packageName)
        } catch (_: Exception) {
            // 忽略：即使不能排除自身，protect() 也能避免回环
        }

        val descriptor = try {
            builder.establish()
        } catch (e: Exception) {
            Log.e(TAG, "建立 VPN 失败", e)
            null
        } ?: return false

        tun = descriptor
        isRunning = true
        startForegroundCompat()

        worker = Thread({ runLoop(descriptor) }, "adoff-dns").apply {
            isDaemon = true
            start()
        }
        return true
    }

    private fun runLoop(descriptor: ParcelFileDescriptor) {
        val fd = descriptor.fileDescriptor

        // 部分设备/模拟器上 establish() 返回的 tun fd 处于非阻塞模式，
        // FileInputStream.read() 会立即返回 -1，导致空转。这里显式设为阻塞模式。
        try {
            val flags = Os.fcntlInt(fd, OsConstants.F_GETFL, 0)
            if (flags and OsConstants.O_NONBLOCK != 0) {
                Os.fcntlInt(fd, OsConstants.F_SETFL, flags and OsConstants.O_NONBLOCK.inv())
            }
        } catch (e: Exception) {
            Log.w(TAG, "设置阻塞模式失败，将使用轮询", e)
        }

        val buffer = ByteArray(32_767)
        Log.i(TAG, "DNS worker started")

        while (isRunning) {
            val length = try {
                Os.read(fd, buffer, 0, buffer.size)
            } catch (e: ErrnoException) {
                if (e.errno == OsConstants.EAGAIN) {
                    SystemClock.sleep(5)
                    continue
                }
                if (isRunning) Log.w(TAG, "读取 VPN 数据失败: errno=${e.errno}", e)
                break
            } catch (e: Exception) {
                if (isRunning) Log.w(TAG, "读取 VPN 数据失败", e)
                break
            }

            if (length <= 0) {
                if (isRunning) SystemClock.sleep(5)
                continue
            }

            try {
                val query = DnsPacket.parse(buffer, length) ?: continue
                if (query.dstPort != 53) continue
                val responsePayload = handleQuery(query.payload) ?: continue
                writePacket(fd, DnsPacket.buildResponse(query, responsePayload))
            } catch (e: Exception) {
                Log.w(TAG, "处理 DNS 包失败", e)
            }
        }

        flushBlocked()
        Log.i(TAG, "DNS worker stopped")
    }

    private fun writePacket(fd: java.io.FileDescriptor, packet: ByteArray) {
        var offset = 0
        while (offset < packet.size) {
            val written = try {
                Os.write(fd, packet, offset, packet.size - offset)
            } catch (e: ErrnoException) {
                if (e.errno == OsConstants.EAGAIN) {
                    SystemClock.sleep(2)
                    continue
                }
                throw e
            }
            if (written <= 0) return
            offset += written
        }
    }

    private fun handleQuery(payload: ByteArray): ByteArray? {
        val question = DnsUtil.parseQuestion(payload) ?: return null
        if (blocklist?.isBlocked(question.name) == true) {
            Log.d(TAG, "blocked ${question.name}")
            if (pendingBlocked.incrementAndGet() >= 5) flushBlocked()
            return DnsUtil.blockedResponse(payload, question.type)
        }
        return forward(payload) ?: DnsUtil.failResponse(payload)
    }

    private fun forward(payload: ByteArray): ByteArray? {
        for (upstream in UPSTREAM_DNS) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                if (!protect(socket)) {
                    socket.close()
                    continue
                }
                socket.soTimeout = 2_500
                val address = InetAddress.getByName(upstream)
                socket.send(DatagramPacket(payload, payload.size, address, 53))

                val responseBuffer = ByteArray(4_096)
                val response = DatagramPacket(responseBuffer, responseBuffer.size)
                socket.receive(response)
                return responseBuffer.copyOf(response.length)
            } catch (e: Exception) {
                Log.w(TAG, "上游 DNS $upstream 失败: ${e.message}")
            } finally {
                runCatching { socket?.close() }
            }
        }
        return null
    }

    private fun flushBlocked() {
        val count = pendingBlocked.getAndSet(0)
        if (count > 0) prefs.addBlocked(count)
    }

    private fun stopVpn() {
        isRunning = false
        // 先关闭 tun，让阻塞中的 Os.read 立即返回；再中断线程。
        runCatching { tun?.close() }
        tun = null
        worker?.interrupt()
        worker = null
        flushBlocked()
        prefs.dnsEnabled = false
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        isRunning = false
        runCatching { tun?.close() }
        tun = null
        flushBlocked()
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_shield)
        .setContentTitle(getString(R.string.notif_vpn_title))
        .setContentText(getString(R.string.notif_vpn_text))
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        .setOngoing(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .build()

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_channel_vpn),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }
}
