package com.hebeu.jw.parcel.ui

import android.content.Context
import android.widget.Toast
import com.hebeu.jw.parcel.PickupDestination

internal fun openPickupDestination(context: Context, destination: PickupDestination): Boolean {
    Toast.makeText(context, "演示版：模拟打开${destination.label}", Toast.LENGTH_SHORT).show()
    return true
}
