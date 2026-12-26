package io.github.madarlevi.duplexprint.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The palette and square edges of the Windows app.
val Ink = Color(0xFF192E35)
val Copper = Color(0xFFD7794D)
val HeaderMuted = Color(0xFFB6C6C4)
private val Sheet = Color(0xFFFAFBF8)

private val light = lightColorScheme(
    primary = Color(0xFFB84420), onPrimary = Color.White,
    background = Color(0xFFF3F2ED), onBackground = Ink,
    surface = Color.White, onSurface = Ink, onSurfaceVariant = Color(0xFF596A6C),
    secondaryContainer = Color(0xFFE8EDE7), onSecondaryContainer = Ink,
    surfaceContainerHigh = Color.White,
    outline = Color(0xFF879491), outlineVariant = Color(0xFFCFD8CF), error = Color(0xFFA43720),
)
private val dark = darkColorScheme(
    primary = Color(0xFFE58A63), onPrimary = Color(0xFF2B1006),
    background = Color(0xFF10191C), onBackground = Color(0xFFE6EBE7),
    surface = Color(0xFF18252A), onSurface = Color(0xFFE6EBE7), onSurfaceVariant = Color(0xFFA9B8B6),
    secondaryContainer = Color(0xFF21343A), onSecondaryContainer = Color(0xFFE6EBE7),
    surfaceContainerHigh = Color(0xFF18252A),
    outline = Color(0xFF71827F), outlineVariant = Color(0xFF33474C), error = Color(0xFFFFA48D),
)
private val square = RoundedCornerShape(0.dp)

@Composable
fun DuplexPrintTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) dark else light,
    shapes = Shapes(square, square, square, square, square),
    content = content,
)

@Composable
fun Label(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(bottom = 6.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
fun Title(text: String) = Text(
    text, Modifier.padding(bottom = 12.dp).semantics { heading() }, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold,
)

@Composable
fun Note(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A bordered block; [quiet] is the tinted variant for instructions. */
@Composable
fun Panel(modifier: Modifier = Modifier, quiet: Boolean = false, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth()
        .background(if (quiet) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
        .padding(18.dp),
    content = content,
)

@Composable
fun PrimaryButton(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) = Button(
    onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled, shape = RectangleShape,
) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }

@Composable
fun SecondaryButton(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) = OutlinedButton(
    onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RectangleShape,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline), contentPadding = PaddingValues(horizontal = 14.dp),
) { Text(text, color = if (enabled) MaterialTheme.colorScheme.onBackground else Color.Unspecified, fontWeight = FontWeight.SemiBold) }

@Composable
fun Field(label: String, value: String, modifier: Modifier = Modifier, lines: Int = 1, hint: String? = null, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, modifier.fillMaxWidth().padding(bottom = 12.dp), label = { Text(label) },
    placeholder = hint?.let { { Text(it) } }, singleLine = lines == 1, minLines = lines,
)

/** A small sheet of paper with a number on it. It stays paper-white in the dark theme too. */
@Composable
fun PaperSheet(text: String, upsideDown: Boolean = false, color: Color = Ink) = Box(
    Modifier.rotate(if (upsideDown) 180f else 0f).size(52.dp, 72.dp).background(Sheet).border(2.dp, color),
    contentAlignment = Alignment.Center,
) { Text(text, fontSize = if (text.length > 2) 15.sp else 30.sp, fontWeight = FontWeight.Bold, color = color) }
