package com.nativebeat.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    Home("home", "Главная", Icons.Rounded.Home),
    Catalog("catalog", "Каталог", Icons.Rounded.Search),
    Library("library", "Мои", Icons.Rounded.LibraryMusic),
}

/**
 * Плавающая нижняя панель: мини-плеер сверху, три вкладки ниже.
 * Подсветка вкладки — один «ползунок», который плавно скользит к выбранному пункту.
 */
@Composable
fun FloatingBottomBar(
    selected: Tab?,
    onSelect: (Tab) -> Unit,
    miniPlayer: @Composable () -> Unit,
) {
    Column(Modifier.navigationBarsPadding().padding(bottom = 10.dp)) {
        miniPlayer()
        BoxWithConstraints(
            Modifier
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp)
                .shadow(12.dp, RoundedCornerShape(26.dp))
                .clip(RoundedCornerShape(26.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(6.dp)
                .fillMaxWidth(),
        ) {
            val tabs = Tab.entries
            val tabWidth = maxWidth / tabs.size
            val index = tabs.indexOf(selected).coerceAtLeast(0)

            // Ползунок скользит с лёгкой «пружиной», как переключатель в настройках телефона
            val pillX by animateDpAsState(
                targetValue = tabWidth * index,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
                label = "pillX",
            )
            Box(
                Modifier
                    .offset(x = pillX)
                    .width(tabWidth)
                    .height(48.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.20f))
            )

            Row(Modifier.fillMaxWidth()) {
                tabs.forEach { tab ->
                    val active = tab == selected
                    val tint by animateColorAsState(
                        if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        tween(250), label = "tint",
                    )
                    Row(
                        Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onSelect(tab) },
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(tab.icon, tab.label, tint = tint)
                        AnimatedVisibility(
                            visible = active,
                            enter = fadeIn(tween(250)) + expandHorizontally(tween(300)),
                            exit = fadeOut(tween(150)) + shrinkHorizontally(tween(250)),
                        ) {
                            Text(
                                tab.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = tint,
                                maxLines = 1,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
