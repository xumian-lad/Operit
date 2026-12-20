package com.ai.assistance.operit.plugins.sticker

import android.content.Context
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.repository.CustomEmojiRepository
import com.ai.assistance.operit.plugins.OperitPlugin
import com.ai.assistance.operit.ui.common.markdown.XmlRenderPlugin
import com.ai.assistance.operit.ui.common.markdown.XmlRenderPluginRegistry
import com.ai.assistance.operit.ui.common.markdown.XmlRenderResult
import com.ai.assistance.operit.util.StickerTags
import com.ai.assistance.operit.util.stream.Stream

/**
 * 表情包渲染：消息中的 `<sticker name="..."></sticker>` 渲染为当前角色目标表情库里同名的图片。
 * 注册为 XML 渲染插件后，Waifu 分句链路（XmlRenderPluginRegistry.supportsTag）也会保留该标签。
 */
object StickerPlugin : OperitPlugin {
    override val id: String = "builtin.sticker"

    override fun register() {
        XmlRenderPluginRegistry.register(StickerXmlRenderPlugin)
    }
}

private object StickerXmlRenderPlugin : XmlRenderPlugin {
    override val id: String = "builtin.sticker.xml-render"

    override fun supports(tagName: String): Boolean {
        return tagName.trim().equals(StickerTags.TAG_NAME, ignoreCase = true)
    }

    override suspend fun resolve(
        context: Context,
        xmlContent: String,
        tagName: String,
        textColor: Color,
        xmlStream: Stream<String>?
    ): XmlRenderResult? {
        val name = StickerTags.extractName(xmlContent)
            ?: return XmlRenderResult.Text(context.getString(R.string.sticker_unnamed_placeholder))
        val file = CustomEmojiRepository.getInstance(context).findStickerFileForActiveTarget(name)
            ?: return XmlRenderResult.Text(context.getString(R.string.sticker_missing_placeholder, name))
        return XmlRenderResult.ComposableRender { modifier, _, _ ->
            AsyncImage(
                model = file,
                contentDescription = name,
                contentScale = ContentScale.Fit,
                modifier = modifier
                    .padding(vertical = 2.dp)
                    .widthIn(max = 160.dp)
                    .heightIn(max = 160.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
        }
    }
}
