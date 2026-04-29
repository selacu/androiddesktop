package com.example.remotedesktop

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.remotedesktop.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var remoteDesktopView: RemoteDesktopView
    private lateinit var connectionManager: ConnectionManager
    
    private var isConnected = false
    private var reconnectAttempts = 0
    private val maxReconnectAttempts = 5
    private val reconnectDelayMs = 3000L // 3秒

    private val mainHandler = Handler(Looper.getMainLooper())
    private val reconnectRunnable = Runnable { attemptReconnect() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupViews()
        setupListeners()
        initConnectionManager()
    }

    private fun setupViews() {
        remoteDesktopView = binding.remoteDesktopView
    }

    private fun setupListeners() {
        binding.btnConnect.setOnClickListener {
            if (isConnected) {
                disconnect()
            } else {
                connect()
            }
        }

        binding.btnReconnect.setOnClickListener {
            attemptReconnect()
        }

        // 设置触摸监听器
        remoteDesktopView.setOnTouchListener { _, event ->
            if (isConnected) {
                handleTouchEvent(event)
            }
            true
        }

        // 迷你断开按钮
        binding.btnDisconnectMini?.setOnClickListener {
            disconnect()
        }
    }

    private fun initConnectionManager() {
        connectionManager = ConnectionManager(object : ConnectionManager.ConnectionListener {
            override fun onConnected() {
                runOnUiThread {
                    isConnected = true
                    reconnectAttempts = 0
                    cancelReconnect()
                    updateUIForConnectedState()
                    Toast.makeText(this@MainActivity, "连接成功", Toast.LENGTH_SHORT).show()
                }
            }

            override fun onDisconnected() {
                runOnUiThread {
                    isConnected = false
                    updateUIForDisconnectedState()
                    Toast.makeText(this@MainActivity, "连接已断开", Toast.LENGTH_SHORT).show()
                }
            }

            override fun onError(error: String, errorCode: Int) {
                runOnUiThread {
                    isConnected = false
                    val errorMessage = when (errorCode) {
                        ConnectionManager.ERROR_NETWORK -> "网络错误: $error"
                        ConnectionManager.ERROR_AUTHENTICATION -> "认证失败: $error"
                        ConnectionManager.ERROR_TIMEOUT -> "连接超时: $error"
                        ConnectionManager.ERROR_CONNECTION_REFUSED -> "连接被拒绝: $error"
                        ConnectionManager.ERROR_UNKNOWN_HOST -> "无法解析主机: $error"
                        ConnectionManager.ERROR_PROTOCOL -> "协议错误: $error"
                        ConnectionManager.ERROR_IO -> "IO错误: $error"
                        else -> "错误: $error"
                    }
                    updateUIForErrorState(errorMessage)
                    Toast.makeText(this@MainActivity, errorMessage, Toast.LENGTH_LONG).show()
                    
                    // 自动重连（除了认证错误）
                    if (errorCode != ConnectionManager.ERROR_AUTHENTICATION && 
                        reconnectAttempts < maxReconnectAttempts) {
                        scheduleReconnect()
                    }
                }
            }

            override fun onFrameUpdate(frameData: ByteArray) {
                runOnUiThread {
                    remoteDesktopView.updateFrame(frameData)
                }
            }

            override fun onStatusUpdate(status: String) {
                runOnUiThread {
                    binding.tvStatus.text = status
                    Toast.makeText(this@MainActivity, status, Toast.LENGTH_SHORT).show()
                }
            }
        })
    }

    private fun connect() {
        val ip = binding.etIp.text.toString().trim()
        val username = binding.etUsername.text.toString().trim()
        val password = binding.etPassword.text.toString().trim()

        if (ip.isEmpty()) {
            binding.etIp.error = "请输入IP地址"
            return
        }

        if (username.isEmpty()) {
            binding.etUsername.error = "请输入用户名"
            return
        }

        if (password.isEmpty()) {
            binding.etPassword.error = "请输入密码"
            return
        }

        // 清除错误提示
        binding.etIp.error = null
        binding.etUsername.error = null
        binding.etPassword.error = null

        // 显示连接中状态
        updateUIForConnectingState()

        // 开始连接
        connectionManager.connect(ip, username, password)
    }

    private fun disconnect() {
        cancelReconnect()
        reconnectAttempts = 0
        connectionManager.disconnect()
    }

    private fun scheduleReconnect() {
        reconnectAttempts++
        binding.tvStatus.text = "尝试重连 (${reconnectAttempts}/${maxReconnectAttempts})..."
        binding.btnReconnect.isEnabled = false
        binding.btnReconnect.visibility = View.VISIBLE
        mainHandler.postDelayed(reconnectRunnable, reconnectDelayMs)
    }

    private fun attemptReconnect() {
        cancelReconnect()
        
        val ip = binding.etIp.text.toString().trim()
        val username = binding.etUsername.text.toString().trim()
        val password = binding.etPassword.text.toString().trim()

        if (ip.isNotEmpty() && username.isNotEmpty() && password.isNotEmpty()) {
            updateUIForConnectingState()
            connectionManager.connect(ip, username, password)
        }
    }

    private fun cancelReconnect() {
        mainHandler.removeCallbacks(reconnectRunnable)
        binding.btnReconnect.isEnabled = true
        binding.btnReconnect.visibility = View.GONE
    }

    private fun handleTouchEvent(event: MotionEvent) {
        // 计算相对于远程桌面的坐标
        val desktopLeft = (remoteDesktopView.width - (remoteDesktopView.getScaledWidth() ?: 0)) / 2f
        val desktopTop = (remoteDesktopView.height - (remoteDesktopView.getScaledHeight() ?: 0)) / 2f
        
        val scaleFactor = remoteDesktopView.getScaleFactor()
        
        // 转换为远程桌面的实际坐标
        val remoteX = ((event.x - desktopLeft) / scaleFactor).toInt().coerceAtLeast(0)
        val remoteY = ((event.y - desktopTop) / scaleFactor).toInt().coerceAtLeast(0)

        // 更新鼠标位置显示
        remoteDesktopView.setMousePosition(remoteX, remoteY)

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                // 鼠标按下
                connectionManager.sendMouseAction(ConnectionManager.MouseAction.PRESS, remoteX, remoteY)
            }
            MotionEvent.ACTION_MOVE -> {
                // 鼠标移动
                connectionManager.sendMouseAction(ConnectionManager.MouseAction.MOVE, remoteX, remoteY)
            }
            MotionEvent.ACTION_UP -> {
                // 鼠标释放
                connectionManager.sendMouseAction(ConnectionManager.MouseAction.RELEASE, remoteX, remoteY)
            }
            MotionEvent.ACTION_CANCEL -> {
                // 触摸取消
                connectionManager.sendMouseAction(ConnectionManager.MouseAction.RELEASE, remoteX, remoteY)
            }
        }
    }

    private fun updateUIForConnectingState() {
        binding.progressBar.visibility = View.VISIBLE
        binding.btnConnect.text = "连接中..."
        binding.btnConnect.isEnabled = false
        binding.etIp.isEnabled = false
        binding.etUsername.isEnabled = false
        binding.etPassword.isEnabled = false
        binding.tvStatus.text = "正在连接..."
        binding.cardConnection.visibility = View.VISIBLE
        binding.cardDesktop.visibility = View.GONE
        binding.btnReconnect.visibility = View.GONE
    }

    private fun updateUIForConnectedState() {
        binding.progressBar.visibility = View.GONE
        binding.btnConnect.text = "断开连接"
        binding.btnConnect.isEnabled = true
        binding.etIp.isEnabled = false
        binding.etUsername.isEnabled = false
        binding.etPassword.isEnabled = false
        binding.tvStatus.text = "已连接"
        binding.cardConnection.visibility = View.GONE
        binding.cardDesktop.visibility = View.VISIBLE
        binding.btnReconnect.visibility = View.GONE
    }

    private fun updateUIForDisconnectedState() {
        binding.progressBar.visibility = View.GONE
        binding.btnConnect.text = "连接"
        binding.btnConnect.isEnabled = true
        binding.etIp.isEnabled = true
        binding.etUsername.isEnabled = true
        binding.etPassword.isEnabled = true
        binding.tvStatus.text = "未连接"
        binding.cardConnection.visibility = View.VISIBLE
        binding.cardDesktop.visibility = View.GONE
        binding.btnReconnect.visibility = View.GONE
    }

    private fun updateUIForErrorState(error: String) {
        binding.progressBar.visibility = View.GONE
        binding.btnConnect.text = "连接"
        binding.btnConnect.isEnabled = true
        binding.etIp.isEnabled = true
        binding.etUsername.isEnabled = true
        binding.etPassword.isEnabled = true
        binding.tvStatus.text = error
        binding.cardConnection.visibility = View.VISIBLE
        binding.cardDesktop.visibility = View.GONE
    }

    override fun onDestroy() {
        super.onDestroy()
        cancelReconnect()
        connectionManager.disconnect()
    }

    override fun onBackPressed() {
        if (isConnected) {
            // 如果已连接，先提示用户
            Toast.makeText(this, "按返回键再次确认退出", Toast.LENGTH_SHORT).show()
            super.onBackPressed()
        } else {
            super.onBackPressed()
        }
    }
}
