#!/usr/bin/env python3
from pathlib import Path

path = (
    Path(".")
    / "mobile"
    / "src"
    / "main"
    / "java"
    / "be"
    / "mygod"
    / "vpnhotspot"
    / "ui"
    / "profile"
    / "ProfileComponents.kt"
)
content = path.read_text(encoding="utf-8")

# Remove any scrollIndicatorState import
content = content.replace(
    "import androidx.compose.material3.scrollIndicatorState\n", ""
)
content = content.replace(
    "import be.mygod.vpnhotspot.ui.scrollIndicatorState\n", ""
)

# Use standard LazyColumn modifier without nonInteractiveVerticalScrollbar
content = content.replace(
    "            modifier = Modifier\n                .fillMaxWidth()\n                .weight(1f, fill = false)\n                .nonInteractiveVerticalScrollbar(listState.scrollIndicatorState),",
    "            modifier = Modifier\n                .fillMaxWidth()\n                .weight(1f, fill = false),",
)

path.write_text(content, encoding="utf-8")
print("Updated ProfileComponents.kt")
