package com.kevin.descargador

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.kevin.descargador.ui.AppRaiz

/** Estado compartido entre "Compartir" (Intent) y la interfaz. */
object Compartido {
    val url = mutableStateOf("")
    val pestana = mutableIntStateOf(0)

    /** true si el enlace llegó pegado o compartido: se busca sin esperar. */
    @Volatile
    var instantaneo = false
}

class MainActivity : ComponentActivity() {

    private val pedirPermiso = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        recibir(intent)
        if (Build.VERSION.SDK_INT >= 33) pedirPermiso.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent {
            val colores = derivar(Ajustes.paleta.value)
            val vista = LocalView.current
            SideEffect {
                val c = WindowCompat.getInsetsController(window, vista)
                c.isAppearanceLightStatusBars = colores.claro
                c.isAppearanceLightNavigationBars = colores.claro
            }
            CompositionLocalProvider(LocalColores provides colores) {
                AppRaiz()
            }
        }
    }

    // El ícono se cambia solo cuando el usuario sale de la app (si no, Android la cerraría).
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        Iconos.aplicarPendiente(applicationContext)
    }

    override fun onDestroy() {
        if (isFinishing) Iconos.aplicarPendiente(applicationContext)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        recibir(intent)
    }

    private fun recibir(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) {
            extraerEnlace(i.getStringExtra(Intent.EXTRA_TEXT))?.let {
                Compartido.instantaneo = true
                Compartido.url.value = it
                Compartido.pestana.intValue = 0
            }
        }
    }
}
