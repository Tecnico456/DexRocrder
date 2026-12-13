package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.TipsAndUpdates
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.DarkBg
import com.example.ui.theme.DarkSurface
import com.example.ui.theme.DarkSurfaceVariant
import com.example.ui.theme.RedPrimary

private data class ShortcutDocItem(
    val keys: List<String>,
    val altKeys: List<String>? = null,
    val title: String,
    val subtitle: String
)

/**
 * Painel lateral direito ("Ajuda & Atalhos") otimizado para Samsung DeX:
 * - Desliza pela direita preservando a barra de navegação esquerda intacta.
 * - Exibe todos os atalhos físicos com badges de tecla de alto contraste,
 *   nota transparente de foco de janela no DeX e resumo rápido da Pílula Flutuante.
 */
@Composable
fun HelpSideSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = visible) {
        onDismiss()
    }

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.58f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
                    .testTag("help_sheet_scrim")
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(initialOffsetX = { fullWidth -> fullWidth }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { fullWidth -> fullWidth }) + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            Surface(
                color = DarkSurface,
                tonalElevation = 12.dp,
                shadowElevation = 24.dp,
                shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 430.dp)
                    .border(
                        width = 1.dp,
                        color = BorderSubtle,
                        shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
                    )
                    .testTag("help_side_sheet_panel")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    // Cabeçalho fixo
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(CyanAccent.copy(alpha = 0.16f))
                                .border(1.dp, CyanAccent.copy(alpha = 0.5f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Keyboard,
                                contentDescription = null,
                                tint = CyanAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Ajuda & Atalhos DeX",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                            Text(
                                text = "Teclado físico, Pílula Flutuante e Webcam rápida",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_close_help_sheet")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Fechar painel Ajuda",
                                tint = Color.White
                            )
                        }
                    }

                    HorizontalDivider(color = BorderSubtle)

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Nota transparente sobre foco de janela no Samsung DeX
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(CyanAccent.copy(alpha = 0.10f))
                                .border(1.dp, CyanAccent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .padding(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "Informação de foco",
                                tint = CyanAccent,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Os atalhos de teclado funcionam enquanto a janela do DexRecorder estiver em foco no Samsung DeX. Em jogos ou apps em tela cheia, clique na aba da Pílula Flutuante no canto da tela em 1 clique para pausar, parar ou ligar/desligar a Webcam.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFE2E8F0),
                                lineHeight = 18.sp
                            )
                        }

                        // Categoria 1: Gravação
                        ShortcutCategorySection(
                            title = "Gravação",
                            icon = Icons.Default.FiberManualRecord,
                            accentColor = RedPrimary,
                            items = listOf(
                                ShortcutDocItem(
                                    keys = listOf("Ctrl", "R"),
                                    title = "Iniciar gravação",
                                    subtitle = "Inicia o fluxo de captura quando o gravador estiver pronto."
                                ),
                                ShortcutDocItem(
                                    keys = listOf("Ctrl", "P"),
                                    title = "Pausar / Retomar",
                                    subtitle = "Pausa ou retoma mantendo áudio e vídeo sincronizados."
                                ),
                                ShortcutDocItem(
                                    keys = listOf("Ctrl", "S"),
                                    title = "Parar gravação",
                                    subtitle = "Finaliza e salva o arquivo MP4 em Filmes/DexRecorder."
                                ),
                                ShortcutDocItem(
                                    keys = listOf("Ctrl", "M"),
                                    title = "Microfone (Mudo / Ativo)",
                                    subtitle = "Silencia/reativa o microfone ao vivo no Mixer PCM durante a gravação ou alterna mantendo o áudio interno."
                                )
                            )
                        )

                        // Categoria 2: Câmera & Facecam
                        ShortcutCategorySection(
                            title = "Câmera & Facecam",
                            icon = Icons.Default.Videocam,
                            accentColor = CyanAccent,
                            items = listOf(
                                ShortcutDocItem(
                                    keys = listOf("Ctrl", "Shift", "C"),
                                    title = "Ligar / Desligar Webcam",
                                    subtitle = "Abre ou fecha a janela flutuante da Facecam instantaneamente."
                                ),
                                ShortcutDocItem(
                                    keys = listOf("Ctrl", "Shift", "F"),
                                    title = "Alternar câmera",
                                    subtitle = "Alterna Frontal ⇄ Traseira (inclui USB se conectada e autorizada)."
                                )
                            )
                        )

                        // Categoria 3: Controles DeX
                        ShortcutCategorySection(
                            title = "Controles DeX",
                            icon = Icons.Default.DesktopWindows,
                            accentColor = Color(0xFF38BDF8),
                            items = listOf(
                                ShortcutDocItem(
                                    keys = listOf("Ctrl", "B"),
                                    title = "Pincel na tela",
                                    subtitle = "Ativa ou desativa a camada de desenho sobre a tela."
                                ),
                                ShortcutDocItem(
                                    keys = listOf("Ctrl", "H"),
                                    title = "Encolher / Expandir Pílula",
                                    subtitle = "Recolhe ou expande a Mini Barra Flutuante na borda do monitor."
                                ),
                                ShortcutDocItem(
                                    keys = listOf("F1"),
                                    altKeys = listOf("Ctrl", "/"),
                                    title = "Abrir / Fechar Ajuda",
                                    subtitle = "Funciona também com / do teclado numérico (ABNT2/PT) e Esc para fechar."
                                )
                            )
                        )

                        // Resumo rápido da Pílula Flutuante e Webcam
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(DarkSurfaceVariant)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.TipsAndUpdates,
                                    contentDescription = null,
                                    tint = Color(0xFFFACC15),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Dicas Rápidas: Pílula & Webcam",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                            Text(
                                text = "• Modo Pronto: a Pílula abre junto com o app exibindo Gravar (REC), Webcam em 1 clique e Encolher.\n" +
                                    "• Tela limpa ao gravar: ao iniciar, a Pílula encolhe automaticamente para a borda e reexpande ao encerrar.\n" +
                                    "• Troca rápida na Webcam: clique sobre a janela da Facecam para revelar Alternar Câmera, Formato, Girar 90° e Fechar.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 19.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortcutCategorySection(
    title: String,
    icon: ImageVector,
    accentColor: Color,
    items: List<ShortcutDocItem>
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DarkSurfaceVariant)
            .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }

        items.forEachIndexed { index, item ->
            if (index > 0) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
            }
            ShortcutRow(item = item)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortcutRow(item: ShortcutDocItem) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                KeyCombinationBadges(item.keys)
                if (item.altKeys != null) {
                    Text(
                        text = "ou",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 3.dp, vertical = 4.dp)
                    )
                    KeyCombinationBadges(item.altKeys)
                }
            }
        }
        Text(
            text = item.subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 16.sp
        )
    }
}

@Composable
private fun KeyCombinationBadges(keys: List<String>) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        keys.forEachIndexed { idx, label ->
            if (idx > 0) {
                Text(
                    text = "+",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold
                )
            }
            KeycapBadge(label = label)
        }
    }
}

@Composable
private fun KeycapBadge(label: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(DarkBg)
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            color = Color(0xFFF8FAFC)
        )
    }
}
