package com.hdlivecam.provision

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hdlivecam.provision.ui.AppScreens
import com.hdlivecam.provision.ui.theme.HDlivecamTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            HDlivecamTheme {
                Surface(Modifier.fillMaxSize()) {
                    val vm: ProvisionViewModel = viewModel()
                    AppScreens(vm)
                }
            }
        }
    }
}
