package com.raven.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button

class MainActivity : Activity() {

    private lateinit var btn: Button
    private val perms: Array<String> get() = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.CALL_PHONE)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        btn = Button(this).apply {
            textSize = 34f
            gravity = Gravity.CENTER
            setOnClickListener { toggle() }
        }
        setContentView(btn)
        if (savedInstanceState == null && !VoiceService.isRunning) toggle()
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val on = VoiceService.isRunning
        btn.text = if (on) "ريفن يعمل\nاضغط للإيقاف" else "ريفن متوقف\nاضغط للتشغيل"
        btn.contentDescription = btn.text.toString().replace("\n", ". ")
    }

    private fun toggle() {
        if (VoiceService.isRunning) {
            stopService(Intent(this, VoiceService::class.java))
            btn.postDelayed({ refresh() }, 300)
            return
        }
        val missing = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1) else startVoice()
    }

    private fun startVoice() {
        startForegroundService(Intent(this, VoiceService::class.java))
        btn.postDelayed({ refresh() }, 300)
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        val core = listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
        if (core.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) startVoice()
    }
}
