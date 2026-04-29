package com.example.remotedesktop

import android.util.Log
import java.io.*
import java.net.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class ConnectionManager(private val listener: ConnectionListener) {

    private val TAG = "ConnectionManager"
    
    private var socket: Socket? = null
    private var outputStream: BufferedOutputStream? = null
    private var inputStream: BufferedInputStream? = null
    private val isRunning = AtomicBoolean(false)
    private val isConnected = AtomicBoolean(false)
    private val executorService: ExecutorService = Executors.newCachedThreadPool()
    
    private var serverIp: String? = null
    private var serverPort: Int = DEFAULT_PORT
    private var username: String? = null
    private var password: String? = null
    
    // 远程桌面默认端口
    private val DEFAULT_PORT = 5900
    
    // 网络超时设置（毫秒）
    private val CONNECTION_TIMEOUT = 15000 // 15秒
    private val READ_TIMEOUT = 60000 // 60秒
    private val WRITE_TIMEOUT = 30000 // 30秒
    
    // 最大帧大小（10MB）
    private val MAX_FRAME_SIZE = 10 * 1024 * 1024
    
    // 协议常量
    private val PROTOCOL_VERSION = 1
    private val MAGIC_NUMBER = 0x52445053 // "RDPS" in ASCII

    interface ConnectionListener {
        fun onConnected()
        fun onDisconnected()
        fun onError(error: String, errorCode: Int = ERROR_UNKNOWN)
        fun onFrameUpdate(frameData: ByteArray)
        fun onStatusUpdate(status: String)
    }

    companion object {
        // 错误码定义
        const val ERROR_UNKNOWN = -1
        const val ERROR_NETWORK = 1
        const val ERROR_AUTHENTICATION = 2
        const val ERROR_TIMEOUT = 3
        const val ERROR_CONNECTION_REFUSED = 4
        const val ERROR_UNKNOWN_HOST = 5
        const val ERROR_PROTOCOL = 6
        const val ERROR_IO = 7
    }

    enum class MouseAction {
        PRESS,
        RELEASE,
        MOVE,
        DOUBLE_CLICK,
        RIGHT_PRESS,
        RIGHT_RELEASE,
        SCROLL_UP,
        SCROLL_DOWN
    }

    enum class ConnectionState {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        DISCONNECTING,
        ERROR
    }

    private var currentState = ConnectionState.DISCONNECTED

    fun connect(ip: String, username: String, password: String) {
        this.serverIp = ip
        this.username = username
        this.password = password
        
        // 解析IP和端口
        val (host, port) = parseIpAndPort(ip)
        this.serverPort = port
        
        executorService.execute {
            try {
                currentState = ConnectionState.CONNECTING
                listener.onStatusUpdate("正在连接到 $host:$port...")
                
                // 检查网络状态
                if (!isNetworkAvailable()) {
                    listener.onError("网络不可用，请检查网络连接", ERROR_NETWORK)
                    return@execute
                }
                
                // 创建Socket连接
                Log.d(TAG, "正在连接到 $host:$port...")
                socket = Socket()
                socket?.tcpNoDelay = true
                socket?.keepAlive = true
                socket?.soTimeout = READ_TIMEOUT
                
                // 连接到服务器
                socket?.connect(InetSocketAddress(host, port), CONNECTION_TIMEOUT)
                
                // 检查连接状态
                if (socket?.isConnected != true) {
                    listener.onError("无法建立连接", ERROR_NETWORK)
                    cleanUp()
                    return@execute
                }
                
                // 获取输入输出流（使用缓冲流提高性能）
                outputStream = BufferedOutputStream(socket?.getOutputStream())
                inputStream = BufferedInputStream(socket?.getInputStream())
                
                // 执行握手和认证
                listener.onStatusUpdate("正在进行身份验证...")
                if (performHandshakeAndAuth(username, password)) {
                    isRunning.set(true)
                    isConnected.set(true)
                    currentState = ConnectionState.CONNECTED
                    
                    listener.onStatusUpdate("连接成功，准备接收数据...")
                    listener.onConnected()
                    
                    // 开始接收帧数据
                    startReceivingFrames()
                } else {
                    currentState = ConnectionState.ERROR
                    listener.onError("身份验证失败，请检查用户名和密码", ERROR_AUTHENTICATION)
                    cleanUp()
                }
                
            } catch (e: UnknownHostException) {
                Log.e(TAG, "未知主机: ${e.message}")
                currentState = ConnectionState.ERROR
                listener.onError("无法解析服务器地址: ${e.message}", ERROR_UNKNOWN_HOST)
                cleanUp()
            } catch (e: SocketTimeoutException) {
                Log.e(TAG, "连接超时: ${e.message}")
                currentState = ConnectionState.ERROR
                listener.onError("连接超时，请检查网络连接和服务器状态", ERROR_TIMEOUT)
                cleanUp()
            } catch (e: ConnectException) {
                Log.e(TAG, "连接被拒绝: ${e.message}")
                currentState = ConnectionState.ERROR
                listener.onError("连接被拒绝，请检查服务器端口是否开放", ERROR_CONNECTION_REFUSED)
                cleanUp()
            } catch (e: IOException) {
                Log.e(TAG, "连接错误: ${e.message}")
                currentState = ConnectionState.ERROR
                listener.onError("连接错误: ${e.message}", ERROR_IO)
                cleanUp()
            } catch (e: SecurityException) {
                Log.e(TAG, "安全错误: ${e.message}")
                currentState = ConnectionState.ERROR
                listener.onError("安全错误: ${e.message}", ERROR_NETWORK)
                cleanUp()
            } catch (e: Exception) {
                Log.e(TAG, "连接异常: ${e.message}")
                currentState = ConnectionState.ERROR
                listener.onError("连接异常: ${e.message}", ERROR_UNKNOWN)
                cleanUp()
            }
        }
    }

    private fun parseIpAndPort(ip: String): Pair<String, Int> {
        return if (ip.contains(":")) {
            val parts = ip.split(":")
            val port = try {
                parts[1].toInt()
            } catch (e: NumberFormatException) {
                DEFAULT_PORT
            }
            Pair(parts[0], port)
        } else {
            Pair(ip, DEFAULT_PORT)
        }
    }

    private fun isNetworkAvailable(): Boolean {
        return try {
            // 简单的网络检查
            InetAddress.getByName("8.8.8.8").isReachable(3000)
        } catch (e: Exception) {
            // 如果无法访问Google DNS，仍然尝试连接
            true
        }
    }

    private fun performHandshakeAndAuth(username: String, password: String): Boolean {
        return try {
            // 发送协议握手
            val handshakeData = ByteArrayOutputStream()
            
            // 写入魔数（4字节）
            handshakeData.write(MAGIC_NUMBER shr 24 and 0xFF)
            handshakeData.write(MAGIC_NUMBER shr 16 and 0xFF)
            handshakeData.write(MAGIC_NUMBER shr 8 and 0xFF)
            handshakeData.write(MAGIC_NUMBER and 0xFF)
            
            // 写入协议版本（2字节）
            handshakeData.write(PROTOCOL_VERSION shr 8 and 0xFF)
            handshakeData.write(PROTOCOL_VERSION and 0xFF)
            
            // 写入命令类型：认证请求（1字节）
            handshakeData.write(0x01)
            
            // 写入用户名长度和内容
            val usernameBytes = username.toByteArray(Charsets.UTF_8)
            handshakeData.write(usernameBytes.size shr 8 and 0xFF)
            handshakeData.write(usernameBytes.size and 0xFF)
            handshakeData.write(usernameBytes)
            
            // 写入密码长度和内容
            val passwordBytes = password.toByteArray(Charsets.UTF_8)
            handshakeData.write(passwordBytes.size shr 8 and 0xFF)
            handshakeData.write(passwordBytes.size and 0xFF)
            handshakeData.write(passwordBytes)
            
            // 发送握手数据
            outputStream?.write(handshakeData.toByteArray())
            outputStream?.flush()
            
            // 接收响应
            val responseHeader = ByteArray(8)
            var totalRead = 0
            
            while (totalRead < 8) {
                val read = inputStream?.read(responseHeader, totalRead, 8 - totalRead) ?: -1
                if (read == -1) {
                    Log.e(TAG, "读取响应时连接断开")
                    return false
                }
                totalRead += read
            }
            
            // 解析响应
            val responseMagic = (responseHeader[0].toInt() and 0xFF shl 24) or
                               (responseHeader[1].toInt() and 0xFF shl 16) or
                               (responseHeader[2].toInt() and 0xFF shl 8) or
                               (responseHeader[3].toInt() and 0xFF)
            
            val responseCode = (responseHeader[4].toInt() and 0xFF shl 8) or
                              (responseHeader[5].toInt() and 0xFF)
            
            // 检查魔数
            if (responseMagic != MAGIC_NUMBER) {
                Log.e(TAG, "无效的响应魔数: $responseMagic")
                return false
            }
            
            // 检查响应码（0x0000 = 成功）
            when (responseCode) {
                0x0000 -> {
                    Log.d(TAG, "认证成功")
                    true
                }
                0x0001 -> {
                    Log.e(TAG, "认证失败：用户名或密码错误")
                    false
                }
                0x0002 -> {
                    Log.e(TAG, "认证失败：用户已登录")
                    false
                }
                0x0003 -> {
                    Log.e(TAG, "认证失败：版本不兼容")
                    false
                }
                else -> {
                    Log.e(TAG, "认证失败：未知错误码 $responseCode")
                    false
                }
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "认证错误: ${e.message}")
            false
        }
    }

    private fun startReceivingFrames() {
        executorService.execute {
            val headerBuffer = ByteArray(12) // 魔数(4) + 帧类型(2) + 帧长度(4) + 保留(2)
            
            while (isRunning.get() && socket?.isConnected == true && !socket?.isClosed!!) {
                try {
                    // 读取帧头
                    var totalRead = 0
                    while (totalRead < 12) {
                        val read = inputStream?.read(headerBuffer, totalRead, 12 - totalRead) ?: -1
                        if (read == -1) {
                            // 连接已断开
                            Log.w(TAG, "读取帧头时连接断开")
                            isRunning.set(false)
                            break
                        }
                        totalRead += read
                    }
                    
                    if (!isRunning.get()) break
                    
                    // 解析帧头
                    val magic = (headerBuffer[0].toInt() and 0xFF shl 24) or
                               (headerBuffer[1].toInt() and 0xFF shl 16) or
                               (headerBuffer[2].toInt() and 0xFF shl 8) or
                               (headerBuffer[3].toInt() and 0xFF)
                    
                    val frameType = (headerBuffer[4].toInt() and 0xFF shl 8) or
                                   (headerBuffer[5].toInt() and 0xFF)
                    
                    val frameLength = (headerBuffer[6].toInt() and 0xFF shl 24) or
                                     (headerBuffer[7].toInt() and 0xFF shl 16) or
                                     (headerBuffer[8].toInt() and 0xFF shl 8) or
                                     (headerBuffer[9].toInt() and 0xFF)
                    
                    // 验证魔数
                    if (magic != MAGIC_NUMBER) {
                        Log.w(TAG, "无效的帧魔数: $magic，跳过此帧")
                        continue
                    }
                    
                    // 检查帧大小
                    if (frameLength <= 0 || frameLength > MAX_FRAME_SIZE) {
                        Log.w(TAG, "无效的帧大小: $frameLength 字节，跳过此帧")
                        continue
                    }
                    
                    // 读取帧数据
                    val frameBuffer = ByteArray(frameLength)
                    var frameRead = 0
                    
                    while (frameRead < frameLength) {
                        val read = inputStream?.read(frameBuffer, frameRead, frameLength - frameRead) ?: -1
                        if (read == -1) {
                            Log.w(TAG, "读取帧数据时连接断开")
                            isRunning.set(false)
                            break
                        }
                        frameRead += read
                    }
                    
                    if (!isRunning.get()) break
                    
                    // 处理帧类型
                    when (frameType) {
                        0x0001 -> { // 视频帧
                            listener.onFrameUpdate(frameBuffer)
                        }
                        0x0002 -> { // 心跳包
                            // 响应心跳
                            sendHeartbeatResponse()
                        }
                        0x0003 -> { // 服务器消息
                            val message = String(frameBuffer, Charsets.UTF_8)
                            listener.onStatusUpdate("服务器消息: $message")
                        }
                        0x0004 -> { // 断开通知
                            Log.i(TAG, "服务器请求断开连接")
                            isRunning.set(false)
                            break
                        }
                        else -> {
                            Log.w(TAG, "未知帧类型: $frameType")
                        }
                    }
                    
                } catch (e: SocketTimeoutException) {
                    // 读取超时，发送心跳检查连接
                    try {
                        sendHeartbeat()
                    } catch (ex: Exception) {
                        Log.e(TAG, "发送心跳失败: ${ex.message}")
                        isRunning.set(false)
                    }
                } catch (e: IOException) {
                    Log.e(TAG, "读取错误: ${e.message}")
                    isRunning.set(false)
                    if (isConnected.get()) {
                        listener.onError("连接中断: ${e.message}", ERROR_IO)
                    }
                    break
                } catch (e: Exception) {
                    Log.e(TAG, "接收帧错误: ${e.message}")
                    isRunning.set(false)
                    listener.onError("接收数据错误: ${e.message}", ERROR_UNKNOWN)
                    break
                }
            }
            
            // 循环结束，清理资源
            cleanUp()
            if (isConnected.getAndSet(false)) {
                listener.onDisconnected()
            }
        }
    }

    private fun sendHeartbeat() {
        try {
            val heartbeatData = ByteArray(12)
            // 魔数
            heartbeatData[0] = (MAGIC_NUMBER shr 24).toByte()
            heartbeatData[1] = (MAGIC_NUMBER shr 16).toByte()
            heartbeatData[2] = (MAGIC_NUMBER shr 8).toByte()
            heartbeatData[3] = MAGIC_NUMBER.toByte()
            // 帧类型：心跳请求
            heartbeatData[4] = 0x00
            heartbeatData[5] = 0x05
            // 帧长度：0
            heartbeatData[6] = 0x00
            heartbeatData[7] = 0x00
            heartbeatData[8] = 0x00
            heartbeatData[9] = 0x00
            // 保留
            heartbeatData[10] = 0x00
            heartbeatData[11] = 0x00
            
            outputStream?.write(heartbeatData)
            outputStream?.flush()
            
        } catch (e: Exception) {
            throw e
        }
    }

    private fun sendHeartbeatResponse() {
        try {
            val responseData = ByteArray(12)
            // 魔数
            responseData[0] = (MAGIC_NUMBER shr 24).toByte()
            responseData[1] = (MAGIC_NUMBER shr 16).toByte()
            responseData[2] = (MAGIC_NUMBER shr 8).toByte()
            responseData[3] = MAGIC_NUMBER.toByte()
            // 帧类型：心跳响应
            responseData[4] = 0x00
            responseData[5] = 0x06
            // 帧长度：0
            responseData[6] = 0x00
            responseData[7] = 0x00
            responseData[8] = 0x00
            responseData[9] = 0x00
            // 保留
            responseData[10] = 0x00
            responseData[11] = 0x00
            
            outputStream?.write(responseData)
            outputStream?.flush()
            
        } catch (e: Exception) {
            Log.e(TAG, "发送心跳响应失败: ${e.message}")
        }
    }

    fun sendMouseAction(action: MouseAction, x: Int, y: Int) {
        executorService.execute {
            try {
                if (outputStream == null || !isConnected.get() || socket?.isConnected != true) {
                    Log.w(TAG, "无法发送鼠标事件：连接未建立")
                    return@execute
                }
                
                // 构建鼠标事件数据
                val actionCode = when (action) {
                    MouseAction.PRESS -> 0x0001
                    MouseAction.RELEASE -> 0x0002
                    MouseAction.MOVE -> 0x0003
                    MouseAction.DOUBLE_CLICK -> 0x0004
                    MouseAction.RIGHT_PRESS -> 0x0005
                    MouseAction.RIGHT_RELEASE -> 0x0006
                    MouseAction.SCROLL_UP -> 0x0007
                    MouseAction.SCROLL_DOWN -> 0x0008
                }
                
                // 构建完整数据包
                val packetSize = 12 + 10 // 帧头12字节 + 事件数据10字节
                val packet = ByteArray(packetSize)
                
                // 帧头
                // 魔数
                packet[0] = (MAGIC_NUMBER shr 24).toByte()
                packet[1] = (MAGIC_NUMBER shr 16).toByte()
                packet[2] = (MAGIC_NUMBER shr 8).toByte()
                packet[3] = MAGIC_NUMBER.toByte()
                // 帧类型：鼠标事件
                packet[4] = 0x00
                packet[5] = 0x10
                // 帧长度：10字节
                packet[6] = 0x00
                packet[7] = 0x00
                packet[8] = 0x00
                packet[9] = 0x0A
                // 保留
                packet[10] = 0x00
                packet[11] = 0x00
                
                // 鼠标事件数据
                // 动作码（2字节）
                packet[12] = (actionCode shr 8).toByte()
                packet[13] = actionCode.toByte()
                // X坐标（4字节）
                packet[14] = (x shr 24).toByte()
                packet[15] = (x shr 16).toByte()
                packet[16] = (x shr 8).toByte()
                packet[17] = x.toByte()
                // Y坐标（4字节）
                packet[18] = (y shr 24).toByte()
                packet[19] = (y shr 16).toByte()
                packet[20] = (y shr 8).toByte()
                packet[21] = y.toByte()
                
                // 发送数据
                synchronized(this) {
                    outputStream?.write(packet)
                    outputStream?.flush()
                }
                
                Log.d(TAG, "发送鼠标事件: action=$action, x=$x, y=$y")
                
            } catch (e: IOException) {
                Log.e(TAG, "发送鼠标事件错误: ${e.message}")
                isRunning.set(false)
                if (isConnected.get()) {
                    listener.onError("发送数据失败，连接可能已断开: ${e.message}", ERROR_IO)
                }
            } catch (e: Exception) {
                Log.e(TAG, "发送鼠标事件异常: ${e.message}")
            }
        }
    }

    fun sendKeyboardEvent(keyCode: Int, isPressed: Boolean) {
        executorService.execute {
            try {
                if (outputStream == null || !isConnected.get() || socket?.isConnected != true) {
                    Log.w(TAG, "无法发送键盘事件：连接未建立")
                    return@execute
                }
                
                // 构建键盘事件数据
                val actionCode = if (isPressed) 0x0001 else 0x0002
                
                // 构建完整数据包
                val packetSize = 12 + 6 // 帧头12字节 + 事件数据6字节
                val packet = ByteArray(packetSize)
                
                // 帧头
                // 魔数
                packet[0] = (MAGIC_NUMBER shr 24).toByte()
                packet[1] = (MAGIC_NUMBER shr 16).toByte()
                packet[2] = (MAGIC_NUMBER shr 8).toByte()
                packet[3] = MAGIC_NUMBER.toByte()
                // 帧类型：键盘事件
                packet[4] = 0x00
                packet[5] = 0x11
                // 帧长度：6字节
                packet[6] = 0x00
                packet[7] = 0x00
                packet[8] = 0x00
                packet[9] = 0x06
                // 保留
                packet[10] = 0x00
                packet[11] = 0x00
                
                // 键盘事件数据
                // 动作码（2字节）
                packet[12] = (actionCode shr 8).toByte()
                packet[13] = actionCode.toByte()
                // 键码（4字节）
                packet[14] = (keyCode shr 24).toByte()
                packet[15] = (keyCode shr 16).toByte()
                packet[16] = (keyCode shr 8).toByte()
                packet[17] = keyCode.toByte()
                
                // 发送数据
                synchronized(this) {
                    outputStream?.write(packet)
                    outputStream?.flush()
                }
                
                Log.d(TAG, "发送键盘事件: keyCode=$keyCode, isPressed=$isPressed")
                
            } catch (e: IOException) {
                Log.e(TAG, "发送键盘事件错误: ${e.message}")
                isRunning.set(false)
                if (isConnected.get()) {
                    listener.onError("发送数据失败，连接可能已断开: ${e.message}", ERROR_IO)
                }
            } catch (e: Exception) {
                Log.e(TAG, "发送键盘事件异常: ${e.message}")
            }
        }
    }

    fun disconnect() {
        currentState = ConnectionState.DISCONNECTING
        isRunning.set(false)
        
        // 发送断开通知
        try {
            val disconnectData = ByteArray(12)
            // 魔数
            disconnectData[0] = (MAGIC_NUMBER shr 24).toByte()
            disconnectData[1] = (MAGIC_NUMBER shr 16).toByte()
            disconnectData[2] = (MAGIC_NUMBER shr 8).toByte()
            disconnectData[3] = MAGIC_NUMBER.toByte()
            // 帧类型：断开请求
            disconnectData[4] = 0x00
            disconnectData[5] = 0x04
            // 帧长度：0
            disconnectData[6] = 0x00
            disconnectData[7] = 0x00
            disconnectData[8] = 0x00
            disconnectData[9] = 0x00
            // 保留
            disconnectData[10] = 0x00
            disconnectData[11] = 0x00
            
            outputStream?.write(disconnectData)
            outputStream?.flush()
            
        } catch (e: Exception) {
            Log.w(TAG, "发送断开通知失败: ${e.message}")
        }
        
        cleanUp()
        
        if (isConnected.getAndSet(false)) {
            currentState = ConnectionState.DISCONNECTED
            listener.onDisconnected()
        }
    }

    private fun cleanUp() {
        try {
            isRunning.set(false)
            
            // 关闭输出流
            try {
                outputStream?.close()
            } catch (e: Exception) {
                Log.e(TAG, "关闭输出流错误: ${e.message}")
            }
            outputStream = null
            
            // 关闭输入流
            try {
                inputStream?.close()
            } catch (e: Exception) {
                Log.e(TAG, "关闭输入流错误: ${e.message}")
            }
            inputStream = null
            
            // 关闭Socket
            try {
                socket?.close()
            } catch (e: Exception) {
                Log.e(TAG, "关闭Socket错误: ${e.message}")
            }
            socket = null
            
            currentState = ConnectionState.DISCONNECTED
            Log.d(TAG, "连接已清理")
            
        } catch (e: Exception) {
            Log.e(TAG, "清理资源错误: ${e.message}")
        }
    }

    fun isConnected(): Boolean {
        return isConnected.get() && isRunning.get() && 
               socket?.isConnected == true && socket?.isClosed == false
    }

    fun getConnectionState(): ConnectionState {
        return currentState
    }

    fun getServerInfo(): Pair<String, Int> {
        return Pair(serverIp ?: "", serverPort)
    }
}
