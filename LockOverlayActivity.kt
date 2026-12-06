package com.example.focusandsalat

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Écran de blocage plein écran, visible même téléphone verrouillé. */
class LockOverlayActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {}
        })
        val salat = intent.getStringExtra("reason") == "salat"
        val name = intent.getStringExtra("name").orEmpty()
        setContent { Overlay(salat, name) { goHome() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    private fun goHome() {
        startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }
}

@Composable
private fun Overlay(salat: Boolean, name: String, onClick: () -> Unit) {
    val top = if (salat) Color(0xFF451A03) else Color(0xFF064E3B)
    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(top, Color(0xFF090D16))))
            .padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("🔒", fontSize = 56.sp)
        Text(
            if (salat) "Heure de $name" else "Quota 2h épuisé",
            color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center
        )
        Text(
            if (salat) "La prière est meilleure que le divertissement. Pose ton téléphone."
            else "Retourne étudier ! Ton quota mensuel de divertissement est terminé.",
            color = Color(0xFFCBD5E1), fontSize = 16.sp, textAlign = TextAlign.Center
        )
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (salat) Color(0xFFF59E0B) else Color(0xFF10B981),
                contentColor = Color(0xFF090D16)
            )
        ) { Text(if (salat) "J’y vais prier" else "Retourner étudier", fontWeight = FontWeight.Bold) }
    }
}
