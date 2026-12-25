@file:OptIn(ExperimentalWasmJsInterop::class)

package io.github.youndie.kachok.remote.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.io.encoding.Base64

/**
 * The browser draws it, with the system's faces. A page is not told what those are and gets none of their files, but whatever a canvas
 * is asked to write is written with them.
 */
internal class BrowserWords : ForeignWords {
    /** The app's own faces are here a second time, for the canvas, and only once there is something to write. */
    private var hasFaces by mutableStateOf(false)
    private var isAsked = false
    private val drawn = LinkedHashMap<Asked, ForeignWords.Picture>()

    override fun Density.drawn(
        text: String,
        style: TextStyle,
        face: ForeignWords.Face,
        width: Int,
        maxLines: Int,
    ): ForeignWords.Picture {
        if (!isAsked) {
            isAsked = true
            loadFaces { hasFaces = true }
        }
        val size = style.fontSize.toPx()
        val asked = Asked(text, style, face, width, maxLines, density, hasFaces)
        drawn.remove(asked)?.let { return it.also { drawn[asked] = it } }
        val bleed = (size / 2).toInt()
        val png =
            draw(
                text,
                "${style.fontWeight?.weight ?: 400} ${size}px ${face.css}",
                "#" + (style.color.toArgb() and 0xFFFFFF).toString(16).padStart(6, '0'),
                style.lineHeight.toPx(),
                width,
                maxLines,
                bleed,
            )
        val picture =
            ForeignWords.Picture(Base64.decode(png.drop(1)).decodeToImageBitmap(), bleed, isRightToLeft = png[0] == 'R')
        if (drawn.size == KEPT) drawn.remove(drawn.keys.first())
        drawn[asked] = picture
        return picture
    }

    private data class Asked(
        val text: String,
        val style: TextStyle,
        val face: ForeignWords.Face,
        val width: Int,
        val maxLines: Int,
        val density: Float,
        val hasFaces: Boolean,
    )

    private val ForeignWords.Face.css: String
        get() =
            when (this) {
                ForeignWords.Face.SANS -> "\"kachok sans\", \"kachok cyrillic\", system-ui, sans-serif"
                ForeignWords.Face.SERIF -> "\"kachok serif\", serif"
                ForeignWords.Face.MONO -> "\"kachok mono\", monospace"
            }

    private companion object {
        /** More than a screen of rows and the pages over it. */
        const val KEPT = 200
    }
}

/** The names are those of `index.html`. A face that does not come is as good as one that did: the system's is written instead. */
@JsFun(
    """(loaded) => {
        const faces = ['400 16px "kachok sans"', '400 16px "kachok cyrillic"', '600 16px "kachok serif"', '400 16px "kachok mono"'];
        Promise.allSettled(faces.map((face) => document.fonts.load(face, 'a\u0416'))).then(() => loaded());
    }""",
)
private external fun loadFaces(loaded: () -> Unit)

/** `R` where the text runs from right to left, or else `L`, and then a PNG in Base64: a string is what crosses to Kotlin whole. */
@JsFun(
    """(text, font, colour, line, width, maxLines, bleed) => {
        const canvas = document.createElement('canvas');
        const pen = canvas.getContext('2d');
        const letter = text.match(/\p{L}/u);
        const isRtl = letter !== null
            && /[\p{Script=Hebrew}\p{Script=Arabic}\p{Script=Syriac}\p{Script=Thaana}\p{Script=Nko}]/u.test(letter[0]);
        const prepare = () => {
            pen.font = font;
            pen.fillStyle = colour;
            pen.direction = isRtl ? 'rtl' : 'ltr';
            pen.textAlign = isRtl ? 'right' : 'left';
        };
        prepare();
        const wide = (words) => pen.measureText(words).width;
        const cut = (words, by) => typeof Intl.Segmenter === 'function'
            ? Array.from(new Intl.Segmenter(undefined, { granularity: by }).segment(words), (it) => it.segment)
            : by === 'word' ? words.split(/(?<=\s)/u) : Array.from(words);

        // A mark that ends something stays with the word before it, and one that opens something with the word after it.
        const words = [];
        for (const word of cut(text.replace(/\s+/gu, ' ').trim(), 'word')) {
            const last = words.length - 1;
            const joins = last >= 0 && word !== ' '
                && ((/^\p{P}+$/u.test(word) && !/^[\p{Ps}\p{Pi}]/u.test(word) && !words[last].endsWith(' ')) || /[\p{Ps}\p{Pi}]$/u.test(words[last]));
            if (joins) words[last] += word; else words.push(word);
        }
        const lines = [];
        let now = '';
        const next = () => { lines.push(now.trimEnd()); now = ''; };
        for (const word of words) {
            if (now !== '' && wide((now + word).trimEnd()) > width) next();
            if (now === '' && word === ' ') continue;
            if (wide(word.trimEnd()) <= width) { now += word; continue; }
            for (const sign of cut(word, 'grapheme')) {
                if (now !== '' && wide(now + sign) > width) next();
                now += sign;
            }
        }
        next();
        if (lines.length > maxLines) {
            const signs = cut(lines.splice(maxLines - 1).join(' '), 'grapheme');
            let least = 0;
            let most = signs.length;
            while (least < most) {
                const middle = (least + most + 1) >> 1;
                if (wide(signs.slice(0, middle).join('').trimEnd() + '\u2026') <= width) least = middle; else most = middle - 1;
            }
            lines.push(signs.slice(0, least).join('').trimEnd() + '\u2026');
        }

        const widest = Math.max(1, Math.min(width, Math.ceil(Math.max(...lines.map(wide)))));
        canvas.width = widest + 2 * bleed;
        canvas.height = Math.round(line * lines.length) + 2 * bleed;
        prepare();
        const height = pen.measureText('x');
        const base = (line + height.fontBoundingBoxAscent - height.fontBoundingBoxDescent) / 2;
        lines.forEach((words, at) => pen.fillText(words, bleed + (isRtl ? widest : 0), bleed + Math.round(line * at + base)));
        return (isRtl ? 'R' : 'L') + canvas.toDataURL('image/png').split(',')[1];
    }""",
)
private external fun draw(
    text: String,
    font: String,
    colour: String,
    line: Float,
    width: Int,
    maxLines: Int,
    bleed: Int,
): String
