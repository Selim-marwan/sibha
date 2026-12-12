package com.sibha.overlay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var orb: SibhaOrbView
    private lateinit var toggle: TextView
    private lateinit var status: TextView
    private lateinit var reset: TextView
    private lateinit var permissionHint: TextView
    private val chips = LinkedHashMap<Int, TextView>()
    private var pendingEnable = false

    private val stateListener: () -> Unit = {
        runOnUiThread { syncUi(animate = true) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        orb = findViewById(R.id.preview_orb)
        toggle = findViewById(R.id.toggle_button)
        status = findViewById(R.id.status_line)
        reset = findViewById(R.id.reset_button)
        permissionHint = findViewById(R.id.permission_hint)
        chips[33] = findViewById(R.id.chip_33)
        chips[99] = findViewById(R.id.chip_99)
        chips[0] = findViewById(R.id.chip_open)

        orb.setOnClickListener { countTap(it) }
        chips.forEach { (value, chip) ->
            chip.setOnClickListener {
                SibhaState.setTarget(this, value)
                Haptics.tick(it)
            }
        }
        toggle.setOnClickListener { onToggleClicked() }
        reset.setOnClickListener {
            SibhaState.reset(this)
            Haptics.tick(it)
            orb.pulse()
        }

        requestNotificationPermissionIfNeeded()
    }

    override fun onStart() {
        super.onStart()
        SibhaState.addListener(stateListener)
    }

    override fun onStop() {
        SibhaState.removeListener(stateListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (pendingEnable) {
            pendingEnable = false
            if (Settings.canDrawOverlays(this)) {
                startBubble()
            }
        }
        syncUi(animate = false)
    }

    private fun countTap(view: View) {
        val completed = SibhaState.increment(this)
        if (completed) Haptics.complete(this) else Haptics.tick(view)
        orb.pulse()
    }

    private fun onToggleClicked() {
        if (BubbleService.isAlive) {
            stopService(Intent(this, BubbleService::class.java))
            Haptics.tick(toggle)
            toggle.postDelayed({ syncUi(animate = false) }, 250)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            pendingEnable = true
            Toast.makeText(
                this,
                "Allow “Display over other apps” to show the floating sibha",
                Toast.LENGTH_LONG
            ).show()
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
            return
        }
        startBubble()
    }

    private fun startBubble() {
        val intent = Intent(this, BubbleService::class.java)
        startForegroundService(intent)
        Haptics.tick(toggle)
        toggle.postDelayed({ syncUi(animate = false) }, 300)
    }

    private fun syncUi(animate: Boolean) {
        val count = SibhaState.count(this)
        val target = SibhaState.target(this)

        orb.update(count, target, animate)
        status.text = if (target > 0) {
            "$count counted  ·  target $target"
        } else {
            "$count counted  ·  open dhikr"
        }
        chips.forEach { (value, chip) -> styleChip(chip, value == target) }

        val running = BubbleService.isAlive
        toggle.text = if (running) "Turn off floating sibha" else "Enable floating sibha"
        toggle.setTextColor(if (running) 0xFFD8BA7C.toInt() else 0xFF141A16.toInt())
        toggle.setBackgroundResource(
            if (running) R.drawable.bg_toggle_outline else R.drawable.bg_toggle_gold
        )

        permissionHint.visibility =
            if (Settings.canDrawOverlays(this)) View.GONE else View.VISIBLE

        reset.isEnabled = count > 0
        reset.alpha = if (count > 0) 1f else 0.45f
    }

    private fun styleChip(chip: TextView, selected: Boolean) {
        chip.setBackgroundResource(
            if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip_unselected
        )
        chip.setTextColor(if (selected) 0xFF141A16.toInt() else 0xFFD5DDD6.toInt())
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
    }
}
