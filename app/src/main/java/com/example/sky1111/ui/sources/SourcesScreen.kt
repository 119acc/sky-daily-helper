package com.example.sky1111.ui.sources

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sky1111.AppState
import com.example.sky1111.data.UserSource
import com.example.sky1111.ui.components.FullWidthSheet
import com.example.sky1111.ui.components.SectionCard
import com.example.sky1111.ui.components.SectionTitle
import com.example.sky1111.ui.components.SourceStatusRow
import com.example.sky1111.ui.theme.pageBackgroundBrush

/**
 * 检索源页面 —— 独立于通知页：
 *  - 内置源：App 写死，只读展示逐源状态与技术形态标签
 *  - 自定义数据源：用户自己填 JSON 订阅地址（只存本机，用户自行确认有权使用）
 */
@Composable
fun SourcesScreen(state: AppState, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var showAdd by remember { mutableStateOf(false) }
    val all = state.data.search.sources
    val builtin = all.filter { it.kind != "用户订阅" }
    val mine = state.userSources

    // 这页覆盖在 Scaffold 之上：先铺一层不透明底色，再叠渐变（渐变顶部是半透明暖色，不垫底会透出下层页面）
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .background(pageBackgroundBrush())
    ) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // 顶栏：返回 + 标题
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "检索源",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "内置源由 App 维护 · 自定义源由你自己提供",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                Spacer(Modifier.height(8.dp))

                // ---- 内置源 ----
                SectionTitle(text = "内置源", trailing = "${builtin.size} 条 · 随版本更新")
                Spacer(Modifier.height(10.dp))
                SectionCard {
                    if (builtin.isEmpty()) {
                        Text(
                            "暂无检索记录",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        builtin.forEachIndexed { index, s ->
                            SourceStatusRow(s.name, s.status, s.kind)
                            if (index != builtin.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))

                // ---- 自定义数据源 ----
                SectionTitle(text = "自定义数据源", trailing = "${mine.size} 条 · JSON 订阅")
                Spacer(Modifier.height(10.dp))
                SectionCard {
                    Text(
                        "自己提供一个 JSON 地址（GitHub Pages / Gist / 自建服务都行）。生效规则：你提供的大蜡、季蜡、备注会覆盖内置源对应结果，没提供的字段不受影响。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    if (mine.isEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "还没有自定义源",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                    } else {
                        mine.forEachIndexed { index, src ->
                            UserSourceRow(
                                source = src,
                                status = all.firstOrNull { it.kind == "用户订阅" && it.url == src.url }?.status.orEmpty(),
                                onToggle = { state.toggleUserSource(src.id) },
                                onDelete = { state.removeUserSource(src.id) }
                            )
                            if (index != mine.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .clickable { showAdd = true }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "＋ 添加数据源",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    "订阅格式（字段均可缺省）：\n" +
                        "{\"date\":\"2026-12-22\",\"bigCandleMaps\":[\"暮土\"],\"seasonCandleMap\":\"霞谷\",\"notes\":[\"免费魔法：光能药剂\"]}\n" +
                        "date 不是今天时不生效；只接受 http/https 地址。数据只存本机，不上传；源的内容由你自己确认有权使用。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
                Spacer(Modifier.height(60.dp))
            }
        }
    }

    if (showAdd) {
        FullWidthSheet(onDismiss = { showAdd = false }) {
            AddSourceSheet(
                onCancel = { showAdd = false },
                onSave = { name, url ->
                    if (state.addUserSource(name, url)) showAdd = false
                }
            )
        }
    }
}

@Composable
private fun AddSourceSheet(onCancel: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    // 与 AppState 同一套归一规则：去首尾空白、去尾部斜杠、http/https 校验
    fun normalize(raw: String): String? {
        val u = raw.trim().trimEnd('/')
        return if (u.startsWith("http://") || u.startsWith("https://")) u else null
    }

    Text(
        "添加数据源",
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface
    )
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = name,
        onValueChange = { name = it.take(24) },
        label = { Text("名称（可选）") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(10.dp))
    OutlinedTextField(
        value = url,
        onValueChange = { url = it.trim(); error = null },
        label = { Text("数据地址（http/https）") },
        placeholder = { Text("https://example.com/sky.json") },
        singleLine = true,
        isError = error != null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        supportingText = { if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error) },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(14.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable { onCancel() }
                .padding(horizontal = 16.dp, vertical = 9.dp)
        ) {
            Text("取消", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primary)
                .clickable {
                    val u = normalize(url)
                    when {
                        u == null -> error = "只支持 http/https 地址"
                        else -> onSave(name, u)
                    }
                }
                .padding(horizontal = 18.dp, vertical = 9.dp)
        ) {
            Text("保存并刷新", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun UserSourceRow(
    source: UserSource,
    status: String,
    onToggle: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    source.name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "用户订阅",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.18f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                source.url,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (status.isNotBlank() && source.enabled) {
                Spacer(Modifier.height(2.dp))
                Text(
                    status,
                    fontSize = 11.sp,
                    color = if (status.startsWith("失败")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 15.sp
                )
            }
        }
        Switch(checked = source.enabled, onCheckedChange = { onToggle() })
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = "删除",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
