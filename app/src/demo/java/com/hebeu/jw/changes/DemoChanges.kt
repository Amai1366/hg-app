package com.hebeu.jw.changes

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.hebeu.jw.data.demo.DemoData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.ui.MainViewModel
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection

private fun pref(c: Context)=c.getSharedPreferences("hue_synthetic_schedules",Context.MODE_PRIVATE)
fun variantDemoSchedule(c: Context, term: Term) = DemoData.schedule(term).let { data ->
    if (!pref(c).getBoolean("alternate",false)) data else data.copy(sessions=data.sessions.map {
        if(it.courseCode=="DEMO-0") it.copy(room="B305") else it
    })
}
@Composable internal fun DemoChangeControls(vm: MainViewModel) {
    val ctx=LocalContext.current
    if (vm.isDemo()) CampusListSection(header="离线演练", footer="仅本 Demo：刷新两份合成课表，不连接学校。") {
        CampusListRow(title="模拟教室调整", subtitle="切换高数示例教室，再按正常同步路径检查", onClick={
            val p=pref(ctx); p.edit().putBoolean("alternate",!p.getBoolean("alternate",false)).apply()
            vm.refreshHome(true)
        }, chevron=true)
    }
}
