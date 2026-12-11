package com.doubao.imageapp.ui.main

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test

/** 冒烟测试：主流程第一屏能正常渲染（不依赖网络与外部 Key）。 */
class MainScreenTest {

  @get:Rule val composeTestRule = createAndroidComposeRule<ComponentActivity>()

  @Test
  fun pickStep_rendersEntryPoints() {
    composeTestRule.setContent { MainScreen() }

    composeTestRule.onNodeWithText("选择图片").assertExists()
    composeTestRule.onNodeWithText("设置").assertExists()
  }
}
