package com.hebeu.jw.changes

import android.content.Context
import androidx.compose.runtime.Composable
import com.hebeu.jw.data.demo.DemoData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.ui.MainViewModel

@Suppress("UNUSED_PARAMETER")
fun variantDemoSchedule(context: Context, term: Term) = DemoData.schedule(term)
@Suppress("UNUSED_PARAMETER")
@Composable internal fun DemoChangeControls(vm: MainViewModel) = Unit
