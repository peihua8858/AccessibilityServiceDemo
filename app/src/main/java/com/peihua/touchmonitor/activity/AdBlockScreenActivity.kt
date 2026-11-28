package com.peihua.touchmonitor.activity

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.peihua.touchmonitor.ui.AppRouter
import com.peihua.touchmonitor.ui.ServiceApp

class AdBlockScreenActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ServiceApp(defaultPage = AppRouter.AdBlock)
        }
    }
}
