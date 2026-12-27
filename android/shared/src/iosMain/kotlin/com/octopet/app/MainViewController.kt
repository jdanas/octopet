package com.octopet.app

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/** Entry point for the iOS app. Swift sees it as `MainViewControllerKt.MainViewController()`. */
fun MainViewController(): UIViewController {
    val store = IosPetStore()
    lateinit var controller: UIViewController
    val sharer = ShareSheet { controller }
    controller = ComposeUIViewController { OctopetApp(store, sharer) }
    return controller
}
