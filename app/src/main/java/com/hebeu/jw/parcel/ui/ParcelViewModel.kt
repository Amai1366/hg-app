package com.hebeu.jw.parcel.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hebeu.jw.parcel.ParcelDeviceLock
import com.hebeu.jw.parcel.ParcelRepository
import com.hebeu.jw.parcel.ParcelState
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** 独立快递页的 ViewModel：只把生命周期事件和用户操作转给 [ParcelRepository]。 */
class ParcelViewModel(
    private val repository: ParcelRepository,
    private val deviceLock: ParcelDeviceLock,
) : ViewModel() {
    val state: StateFlow<ParcelState> = repository.state
    val hostChanges: SharedFlow<Unit> = repository.hostChanges

    /** 进入前台：首次打开先恢复授权（需要时验证设备锁），已连接则重新核验。 */
    fun onForeground() {
        viewModelScope.launch {
            val alreadyConnected = repository.state.value.connected
            repository.open { deviceLock.verify() }
            repository.onForeground(refreshExisting = alreadyConnected)
        }
    }

    fun onBackground() = repository.onBackground()
    fun connect() = repository.connect()
    fun cancelConnect() = repository.cancelConnect()
    fun refresh() = repository.refresh()
    fun disconnect() = repository.disconnect()
    fun clearNotice() = repository.clearNotice()
}
