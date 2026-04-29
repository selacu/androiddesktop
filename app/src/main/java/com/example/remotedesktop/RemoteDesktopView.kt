package com.example.remotedesktop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import java.io.ByteArrayInputStream

class RemoteDesktopView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var currentBitmap: Bitmap? = null
    private var scaledBitmap: Bitmap? = null
    private var lastUpdateTime: Long = 0
    
    // 鼠标指针相关
    private var mouseX: Int = 0
    private var mouseY: Int = 0
    private var mouseVisible: Boolean = true
    
    // 性能监控
    private var frameCount: Int = 0
    private var lastFpsUpdateTime: Long = 0
    private var currentFps: Int = 0
    
    // 缩放比例
    private var scaleFactor: Float = 1.0f
    private var offsetX: Float = 0f
    private var offsetY: Float = 0f

    init {
        paint.isFilterBitmap = true
        paint.isDither = true
        setBackgroundColor(Color.BLACK)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        
        // 绘制背景
        canvas.drawColor(Color.BLACK)
        
        // 绘制远程桌面图像
        scaledBitmap?.let { bitmap ->
            val left = (width - bitmap.width * scaleFactor) / 2 + offsetX
            val top = (height - bitmap.height * scaleFactor) / 2 + offsetY
            
            canvas.save()
            canvas.translate(left, top)
            canvas.scale(scaleFactor, scaleFactor)
            canvas.drawBitmap(bitmap, 0f, 0f, paint)
            canvas.restore()
            
            // 绘制鼠标指针
            if (mouseVisible) {
                drawMouseCursor(canvas, left, top)
            }
            
            // 绘制FPS（调试用）
            drawFpsInfo(canvas)
        } ?: run {
            // 没有图像时显示提示
            drawPlaceholder(canvas)
        }
    }

    private fun drawMouseCursor(canvas: Canvas, desktopLeft: Float, desktopTop: Float) {
        val cursorSize = 20f
        val cursorX = desktopLeft + mouseX * scaleFactor
        val cursorY = desktopTop + mouseY * scaleFactor
        
        // 绘制简单的十字光标
        val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        cursorPaint.color = Color.RED
        cursorPaint.style = Paint.Style.STROKE
        cursorPaint.strokeWidth = 2f
        
        // 水平线
        canvas.drawLine(
            cursorX - cursorSize, cursorY,
            cursorX + cursorSize, cursorY, cursorPaint
        )
        
        // 垂直线
        canvas.drawLine(
            cursorX, cursorY - cursorSize,
            cursorX, cursorY + cursorSize, cursorPaint
        )
        
        // 中心点
        cursorPaint.style = Paint.Style.FILL
        canvas.drawCircle(cursorX, cursorY, 3f, cursorPaint)
    }

    private fun drawFpsInfo(canvas: Canvas) {
        // 绘制FPS信息（只在调试模式显示）
        // 这里可以根据需要开启或关闭
    }

    private fun drawPlaceholder(canvas: Canvas) {
        val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        placeholderPaint.color = Color.GRAY
        placeholderPaint.textSize = 40f
        placeholderPaint.textAlign = Paint.Align.CENTER
        
        val centerX = width / 2f
        val centerY = height / 2f
        
        canvas.drawText("等待连接...", centerX, centerY, placeholderPaint)
    }

    fun updateFrame(frameData: ByteArray) {
        try {
            val currentTime = System.currentTimeMillis()
            
            // 简单的帧速率控制（可选）
            if (currentTime - lastUpdateTime < 16) { // 约60fps
                return
            }
            lastUpdateTime = currentTime
            
            // 解析图像数据
            val options = BitmapFactory.Options()
            options.inPreferredConfig = Bitmap.Config.ARGB_8888
            
            val newBitmap = BitmapFactory.decodeStream(
                ByteArrayInputStream(frameData),
                null,
                options
            )
            
            if (newBitmap != null) {
                // 释放旧的位图
                currentBitmap?.recycle()
                scaledBitmap?.recycle()
                
                currentBitmap = newBitmap
                
                // 计算最佳缩放比例
                calculateOptimalScale(newBitmap)
                
                // 后UI线程更新
                postInvalidate()
                
                // 更新FPS计数
                updateFpsCount(currentTime)
            }
            
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun calculateOptimalScale(bitmap: Bitmap) {
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        
        if (viewWidth <= 0 || viewHeight <= 0) return
        
        val bitmapWidth = bitmap.width.toFloat()
        val bitmapHeight = bitmap.height.toFloat()
        
        // 计算等比例缩放
        val widthScale = viewWidth / bitmapWidth
        val heightScale = viewHeight / bitmapHeight
        
        // 使用较小的缩放比例以确保完全显示
        scaleFactor = Math.min(widthScale, heightScale)
        
        // 计算缩放后的尺寸
        val scaledWidth = (bitmapWidth * scaleFactor).toInt()
        val scaledHeight = (bitmapHeight * scaleFactor).toInt()
        
        // 创建缩放后的位图
        if (scaledWidth > 0 && scaledHeight > 0) {
            scaledBitmap = Bitmap.createScaledBitmap(
                bitmap,
                scaledWidth,
                scaledHeight,
                true
            )
        }
        
        // 重置偏移
        offsetX = 0f
        offsetY = 0f
    }

    private fun updateFpsCount(currentTime: Long) {
        frameCount++
        if (currentTime - lastFpsUpdateTime >= 1000) {
            currentFps = frameCount
            frameCount = 0
            lastFpsUpdateTime = currentTime
        }
    }

    fun setMousePosition(x: Int, y: Int) {
        this.mouseX = x
        this.mouseY = y
        postInvalidate()
    }

    fun setMouseVisible(visible: Boolean) {
        this.mouseVisible = visible
        postInvalidate()
    }

    fun setScale(factor: Float) {
        this.scaleFactor = Math.max(0.1f, Math.min(factor, 5.0f))
        postInvalidate()
    }

    fun setOffset(x: Float, y: Float) {
        this.offsetX = x
        this.offsetY = y
        postInvalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // 当视图大小改变时重新计算缩放比例
        currentBitmap?.let {
            calculateOptimalScale(it)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        // 释放位图资源
        currentBitmap?.recycle()
        scaledBitmap?.recycle()
        currentBitmap = null
        scaledBitmap = null
    }

    // 获取当前FPS（调试用）
    fun getCurrentFps(): Int {
        return currentFps
    }

    // 获取缩放比例
    fun getScaleFactor(): Float {
        return scaleFactor
    }

    // 获取原始位图宽度
    fun getOriginalWidth(): Int {
        return currentBitmap?.width ?: 0
    }

    // 获取原始位图高度
    fun getOriginalHeight(): Int {
        return currentBitmap?.height ?: 0
    }

    // 获取缩放后的宽度
    fun getScaledWidth(): Int {
        return scaledBitmap?.width ?: 0
    }

    // 获取缩放后的高度
    fun getScaledHeight(): Int {
        return scaledBitmap?.height ?: 0
    }

    // 获取鼠标X坐标
    fun getMouseX(): Int {
        return mouseX
    }

    // 获取鼠标Y坐标
    fun getMouseY(): Int {
        return mouseY
    }

    // 获取鼠标是否可见
    fun isMouseVisible(): Boolean {
        return mouseVisible
    }

    // 清除当前帧
    fun clearFrame() {
        currentBitmap?.recycle()
        scaledBitmap?.recycle()
        currentBitmap = null
        scaledBitmap = null
        scaleFactor = 1.0f
        offsetX = 0f
        offsetY = 0f
        mouseX = 0
        mouseY = 0
        postInvalidate()
    }
}
