package com.attendance.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import com.attendance.app.data.NativeAttendanceStore
import com.attendance.app.ui.AttendanceScreen
import com.attendance.app.ui.LoginScreen
import com.attendance.app.ui.theme.AttendanceTheme
import com.attendance.shared.Role

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        setContent { AttendanceTheme {
            val store = remember { NativeAttendanceStore(applicationContext) }
            var current by remember { mutableStateOf<Pair<Role, String>?>(null) }
            if (current == null) LoginScreen(store) { role, name -> current = role to name }
            else AttendanceScreen(current!!.first, current!!.second, store) {
                store.journal.authToken = ""
                current = null
            }
        } }
    }
}
