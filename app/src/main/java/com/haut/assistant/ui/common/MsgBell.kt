package com.haut.assistant.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.haut.assistant.notify.MessageFeed
import com.haut.assistant.notify.MessageStore

/**
 * 顶栏上的消息铃铛（2026-12-14 用户要求：从 AI 页挪到「我的」右上角）。
 *
 * 角标数字来自 [MessageStore.unreadState]，超过 99 由 [MessageFeed.badge] 收成「99+」。
 * 图标颜色固定白色 —— 顶栏是品牌渐变，跟着 colorScheme 走会在深色模式下变成浅灰。
 */
@Composable
fun MsgBell(onOpen: () -> Unit) {
    val unread by MessageStore.unreadState
    Box(contentAlignment = Alignment.TopEnd) {
        IconButton(onClick = onOpen, modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.Filled.Notifications,
                contentDescription = if (unread > 0) "消息中心，$unread 条未读" else "消息中心",
                tint = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
        val badge = MessageFeed.badge(unread)
        if (badge.isNotEmpty()) {
            Text(
                badge,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onError,
                modifier = Modifier
                    .padding(top = 4.dp, end = 2.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error)
                    .padding(horizontal = 4.dp)
            )
        }
    }
}
