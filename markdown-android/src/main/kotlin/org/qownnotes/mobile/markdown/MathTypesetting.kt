package org.qownnotes.mobile.markdown

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.style.AlignmentSpan
import android.text.style.ReplacementSpan
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.MarkwonVisitor
import kotlin.math.ceil
import org.commonmark.node.Paragraph
import org.scilab.forge.jlatexmath.TeXConstants
import org.scilab.forge.jlatexmath.TeXFormula
import org.scilab.forge.jlatexmath.TeXIcon
import ru.noties.jlatexmath.JLatexMathAndroid
import ru.noties.jlatexmath.awt.AndroidGraphics2D
import ru.noties.jlatexmath.awt.Color

internal class MathPreviewPlugin(context: Context) : AbstractMarkwonPlugin() {
    private val applicationContext = context.applicationContext
    private var remaining = 0

    fun <T> render(enabled: Boolean, block: () -> T): T {
        remaining = if (enabled) 64 else 0
        return try {
            block()
        } finally {
            remaining = 0
        }
    }

    override fun configureVisitor(builder: MarkwonVisitor.Builder) {
        builder.on(MathNode::class.java) { visitor, node ->
            val formula = node.formula
            if (remaining <= 0 || !canTypesetMath(formula.latex)) {
                visitor.builder().append(formula.source)
            } else {
                remaining--
                val center = formula.display && node.parent is Paragraph
                if (center) visitor.ensureNewLine()
                val start = visitor.length()
                // A replacement span must not cross Android layout lines. Keep the TeX as the
                // underlying selectable text; only fold line endings in multiline display math.
                visitor.builder().append(formula.source.replace(Regex("\r?\n"), " "))
                visitor.setSpans(start, MathSpan(applicationContext, formula))
                if (center) {
                    visitor.ensureNewLine()
                    visitor.setSpans(start, AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER))
                }
            }
        }
    }
}

internal class MathSpan(private val context: Context, private val formula: MarkdownFormula) :
    ReplacementSpan() {
    private var iconSize = 0f
    private var icon: TeXIcon? = null

    internal fun iconAt(textSize: Float): TeXIcon? {
        if (textSize == iconSize) return icon
        iconSize = textSize
        icon = try {
            JLatexMathAndroid.init(context)
            TeXFormula(formula.latex).createTeXIcon(
                if (formula.display) TeXConstants.STYLE_DISPLAY else TeXConstants.STYLE_TEXT,
                textSize.coerceIn(1f, 144f)
            ).takeIf { it.iconWidth in 1..2048 && it.iconHeight in 1..512 }
        } catch (_: RuntimeException) {
            null
        }
        return icon
    }

    override fun getSize(
        paint: Paint,
        text: CharSequence,
        start: Int,
        end: Int,
        fm: Paint.FontMetricsInt?
    ): Int {
        val measured = iconAt(paint.textSize)
        if (fm != null) {
            paint.getFontMetricsInt(fm)
            if (measured != null) {
                fm.ascent = minOf(fm.ascent, measured.iconDepth - measured.iconHeight)
                fm.descent = maxOf(fm.descent, measured.iconDepth)
                fm.top = minOf(fm.top, fm.ascent)
                fm.bottom = maxOf(fm.bottom, fm.descent)
            }
        }
        return measured?.iconWidth ?: ceil(paint.measureText(text, start, end)).toInt()
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint
    ) {
        val measured = iconAt(paint.textSize)
        if (measured == null) {
            canvas.drawText(text, start, end, x, y.toFloat(), paint)
            return
        }
        measured.setForeground(Color(paint.color))
        val saved = canvas.save()
        try {
            canvas.translate(x, (y + measured.iconDepth - measured.iconHeight).toFloat())
            measured.paintIcon(null, AndroidGraphics2D().apply { setCanvas(canvas) }, 0, 0)
        } finally {
            canvas.restoreToCount(saved)
        }
    }
}

/**
 * Notes are untrusted. Only pass bounded math to the library, not general TeX commands such as
 * macro definitions (which can change process-global state) or commands that accept resource paths.
 */
internal fun canTypesetMath(latex: String): Boolean {
    if (latex.isBlank() || latex.length > 1024) return false
    var depth = 0
    var operations = 0
    var index = 0
    while (index < latex.length) {
        when (val char = latex[index++]) {
            '\\' -> {
                if (++operations > 96 || index == latex.length) return false
                val start = index++
                if (latex[start].isAsciiLetter()) {
                    while (index < latex.length && latex[index].isAsciiLetter()) index++
                }
                val name = latex.substring(start, index)
                if (name.length == 1 && name[0] in "\\{}%#$&_ ,:;!|") continue
                if (name !in mathCommands) return false
                if ((name == "begin" || name == "end") &&
                    mathEnvironments.find(latex, index)?.range?.first != index
                ) {
                    return false
                }
            }
            '{' -> if (++depth > 16) return false
            '}' -> if (--depth < 0) return false
            '_', '^', '&', '\'', '\n' -> if (++operations > 96) return false
            '%', '#' -> return false
            else -> if (char.isISOControl() && char != '\t' && char != '\r') return false
        }
    }
    return depth == 0
}

private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

private val mathEnvironments = Regex(
    """\s*\{(?:matrix|[pbBvV]matrix|smallmatrix|cases|aligned|gathered)\}"""
)

private val mathCommands = """
    frac dfrac tfrac binom dbinom tbinom sqrt over choose
    sum prod coprod int iint iiint oint lim limsup liminf min max inf sup
    sin cos tan cot sec csc arcsin arccos arctan sinh cosh tanh coth
    log ln exp det gcd ker arg dim deg Pr mod pmod bmod
    alpha beta gamma delta epsilon varepsilon zeta eta theta vartheta iota kappa varkappa
    lambda mu nu xi omicron pi varpi rho varrho sigma varsigma tau upsilon phi varphi chi psi omega
    Gamma Delta Theta Lambda Xi Pi Sigma Upsilon Phi Psi Omega
    times div cdot ast star circ bullet pm mp le leq ge geq ne neq approx sim simeq equiv cong
    propto ll gg in notin ni subset subseteq supset supseteq cup cap setminus emptyset varnothing
    wedge vee neg land lor forall exists nexists partial nabla infty ell hbar Re Im
    left right middle langle rangle lbrace rbrace lceil rceil lfloor rfloor vert Vert
    to gets mapsto leftarrow rightarrow leftrightarrow Leftarrow Rightarrow Leftrightarrow
    longrightarrow longleftarrow longleftrightarrow Longrightarrow Longleftarrow
    Longleftrightarrow uparrow downarrow
    dots ldots cdots vdots ddots quad qquad thinspace medspace thickspace
    hat widehat bar overline underline tilde widetilde dot ddot vec overrightarrow
    overbrace underbrace overset underset stackrel big Big bigg Bigg
    mathrm mathbf mathit mathsf mathtt mathcal mathbb mathfrak boldsymbol text operatorname
    displaystyle textstyle scriptstyle scriptscriptstyle limits nolimits begin end
""".trim().split(Regex("\\s+")).toSet()
