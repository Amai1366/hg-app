package com.hebeu.jw.parcel.ui

import androidx.compose.runtime.Composable
import com.hebeu.jw.parcel.ParcelGraph

@Composable
internal fun ParcelPage(graph: ParcelGraph, viewModels: List<ParcelViewModel>, onBack: () -> Unit) {
    ParcelScreen(viewModels.first(), onBack)
}
