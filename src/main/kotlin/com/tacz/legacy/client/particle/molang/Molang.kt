package com.tacz.legacy.client.particle.molang

import java.util.Random
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToLong

/**
 * 粒子定义里用到的 Molang 表达式的精简解释器（上游由 SBM 的 Mocha 编译器执行）。
 *
 * 支持：数字、变量（`v.`/`variable.`、`t.`/`temp.`、`c.`/`context.`、`q.`/`query.`，大小写不敏感）、
 * `+ - * /`、一元 `- !`、比较、`&& ||`、`??`、`a ? b : c` 与 `a ? b`、括号、`math.*` 函数（三角函数用角度，与 Bedrock 一致）、
 * 多语句（`;` 分隔、`name = expr` 赋值、`return expr`）。未定义变量取 0。
 */
public class MolangExpression private constructor(
    private val node: Node,
    /** 源码，便于日志 */
    public val source: String,
) {
    public fun evaluate(scope: MolangScope): Double = node.eval(scope)

    /** 不依赖任何变量/随机数时为常量 */
    public val isConstant: Boolean get() = node is Node.Num

    public companion object {
        @JvmField
        public val ZERO: MolangExpression = MolangExpression(Node.Num(0.0), "0")

        @JvmStatic
        public fun constant(value: Double): MolangExpression = MolangExpression(Node.Num(value), value.toString())

        /** 解析失败时抛出 [MolangParseException] */
        @JvmStatic
        public fun parse(source: String): MolangExpression {
            val trimmed = source.trim()
            if (trimmed.isEmpty()) return ZERO
            trimmed.toDoubleOrNull()?.let { return constant(it) }
            return MolangExpression(Parser(Lexer(trimmed).tokens()).parseProgram(), trimmed)
        }
    }
}

public class MolangParseException(message: String) : RuntimeException(message)

/** 求值作用域：变量表（键为规范化的 `v.xxx` 等）和随机数源 */
public open class MolangScope(public val random: Random = Random()) {
    private val values = HashMap<String, Double>()

    public open fun get(name: String): Double = values[name] ?: 0.0

    public open fun set(name: String, value: Double) {
        values[name] = value
    }

    /** 表达式里有赋值语句执行过，之前设置的变量可能已经被盖掉 */
    internal var assigned: Boolean = false

    internal fun assign(name: String, value: Double) {
        assigned = true
        set(name, value)
    }

    public fun setVariable(name: String, value: Double) {
        set("v." + name.lowercase(), value)
    }

    public fun clear() {
        values.clear()
    }

    internal companion object {
        /** `variable.foo` → `v.foo`，大小写不敏感 */
        fun normalize(raw: String): String {
            val lower = raw.lowercase()
            val dot = lower.indexOf('.')
            if (dot < 0) return lower
            val prefix = when (val head = lower.substring(0, dot)) {
                "variable" -> "v"
                "temp" -> "t"
                "context" -> "c"
                "query" -> "q"
                else -> head
            }
            return prefix + lower.substring(dot)
        }
    }
}

private sealed class Node {
    abstract fun eval(scope: MolangScope): Double

    class Num(val value: Double) : Node() {
        override fun eval(scope: MolangScope): Double = value
    }

    class Var(val name: String) : Node() {
        override fun eval(scope: MolangScope): Double = scope.get(name)
    }

    class Unary(val op: Char, val operand: Node) : Node() {
        override fun eval(scope: MolangScope): Double {
            val v = operand.eval(scope)
            return if (op == '-') -v else bool(v == 0.0)
        }
    }

    class Binary(val op: String, val left: Node, val right: Node) : Node() {
        override fun eval(scope: MolangScope): Double {
            return when (op) {
                "&&" -> bool(left.eval(scope) != 0.0 && right.eval(scope) != 0.0)
                "||" -> bool(left.eval(scope) != 0.0 || right.eval(scope) != 0.0)
                // 数值语境里没有 null，未定义变量就是 0：左值非 0 时取左值
                "??" -> left.eval(scope).let { if (it != 0.0) it else right.eval(scope) }
                else -> {
                    val a = left.eval(scope)
                    val b = right.eval(scope)
                    when (op) {
                        "+" -> a + b
                        "-" -> a - b
                        "*" -> a * b
                        "/" -> if (b == 0.0) 0.0 else a / b
                        "<" -> bool(a < b)
                        "<=" -> bool(a <= b)
                        ">" -> bool(a > b)
                        ">=" -> bool(a >= b)
                        "==" -> bool(a == b)
                        "!=" -> bool(a != b)
                        else -> 0.0
                    }
                }
            }
        }
    }

    class Ternary(val condition: Node, val whenTrue: Node, val whenFalse: Node?) : Node() {
        override fun eval(scope: MolangScope): Double =
            if (condition.eval(scope) != 0.0) whenTrue.eval(scope) else whenFalse?.eval(scope) ?: 0.0
    }

    class Call(val name: String, val args: List<Node>) : Node() {
        override fun eval(scope: MolangScope): Double {
            fun arg(i: Int): Double = if (i < args.size) args[i].eval(scope) else 0.0
            return when (name) {
                "math.abs" -> abs(arg(0))
                "math.acos" -> Math.toDegrees(Math.acos(arg(0))).finiteOrZero()
                "math.asin" -> Math.toDegrees(Math.asin(arg(0))).finiteOrZero()
                "math.atan" -> Math.toDegrees(Math.atan(arg(0)))
                "math.atan2" -> Math.toDegrees(Math.atan2(arg(0), arg(1)))
                "math.ceil" -> ceil(arg(0))
                "math.clamp" -> arg(0).coerceIn(minOf(arg(1), arg(2)), maxOf(arg(1), arg(2)))
                "math.cos" -> Math.cos(Math.toRadians(arg(0)))
                "math.sin" -> Math.sin(Math.toRadians(arg(0)))
                "math.exp" -> Math.exp(arg(0))
                "math.floor" -> floor(arg(0))
                "math.ln" -> ln(arg(0)).finiteOrZero()
                "math.max" -> maxOf(arg(0), arg(1))
                "math.min" -> minOf(arg(0), arg(1))
                "math.mod" -> arg(1).let { b -> if (b == 0.0) 0.0 else arg(0) % b }
                "math.pow" -> Math.pow(arg(0), arg(1)).finiteOrZero()
                "math.round" -> arg(0).roundToLong().toDouble()
                "math.sqrt" -> Math.sqrt(arg(0)).finiteOrZero()
                "math.trunc" -> arg(0).toLong().toDouble()
                "math.lerp" -> arg(0) + (arg(1) - arg(0)) * arg(2)
                "math.lerprotate" -> lerpRotate(arg(0), arg(1), arg(2))
                "math.min_angle" -> minAngle(arg(0))
                "math.hermite_blend" -> arg(0).let { t -> 3 * t * t - 2 * t * t * t }
                "math.random" -> {
                    val low = arg(0)
                    val high = arg(1)
                    low + scope.random.nextDouble() * (high - low)
                }
                "math.random_integer" -> {
                    val low = Math.round(minOf(arg(0), arg(1)))
                    val high = Math.round(maxOf(arg(0), arg(1)))
                    (low + (scope.random.nextDouble() * (high - low + 1)).toLong()).toDouble()
                }
                "math.die_roll" -> {
                    val count = arg(0).toInt()
                    var sum = 0.0
                    repeat(count.coerceAtLeast(0)) { sum += arg(1) + scope.random.nextDouble() * (arg(2) - arg(1)) }
                    sum
                }
                "math.die_roll_integer" -> {
                    val count = arg(0).toInt()
                    val low = Math.round(arg(1))
                    val high = Math.round(arg(2))
                    var sum = 0.0
                    repeat(count.coerceAtLeast(0)) { sum += (low + (scope.random.nextDouble() * (high - low + 1)).toLong()).toDouble() }
                    sum
                }
                else -> 0.0
            }
        }
    }

    class Assign(val name: String, val value: Node) : Node() {
        override fun eval(scope: MolangScope): Double {
            val v = value.eval(scope)
            scope.assign(name, v)
            return v
        }
    }

    class Return(val value: Node) : Node() {
        override fun eval(scope: MolangScope): Double = value.eval(scope)
    }

    /** 多语句：遇到 return 即返回其值；没有 return 时为 0（Bedrock 复杂表达式语义） */
    class Program(val statements: List<Node>) : Node() {
        override fun eval(scope: MolangScope): Double {
            for (statement in statements) {
                if (statement is Return) return statement.eval(scope)
                statement.eval(scope)
            }
            return 0.0
        }
    }

    companion object {
        fun bool(value: Boolean): Double = if (value) 1.0 else 0.0

        fun Double.finiteOrZero(): Double = if (isNaN() || isInfinite()) 0.0 else this

        fun lerpRotate(start: Double, end: Double, t: Double): Double {
            var delta = (end - start) % 360.0
            if (delta > 180.0) delta -= 360.0
            if (delta < -180.0) delta += 360.0
            return start + delta * t
        }

        fun minAngle(angle: Double): Double {
            var a = angle % 360.0
            if (a >= 180.0) a -= 360.0
            if (a < -180.0) a += 360.0
            return a
        }

        val CONSTANTS = mapOf("math.pi" to Math.PI)
    }
}

private enum class TokenType { NUMBER, IDENT, OPERATOR, LPAREN, RPAREN, COMMA, SEMICOLON, STRING, END }

private data class Token(val type: TokenType, val text: String)

private class Lexer(private val source: String) {
    private var pos = 0

    fun tokens(): List<Token> {
        val result = ArrayList<Token>()
        while (true) {
            val token = next()
            result += token
            if (token.type == TokenType.END) return result
        }
    }

    private fun next(): Token {
        while (pos < source.length && source[pos].isWhitespace()) pos++
        if (pos >= source.length) return Token(TokenType.END, "")
        val c = source[pos]
        if (c.isDigit() || (c == '.' && pos + 1 < source.length && source[pos + 1].isDigit())) {
            val start = pos
            while (pos < source.length && (source[pos].isDigit() || source[pos] == '.')) pos++
            if (pos < source.length && (source[pos] == 'e' || source[pos] == 'E') && pos + 1 < source.length &&
                (source[pos + 1].isDigit() || ((source[pos + 1] == '-' || source[pos + 1] == '+') && pos + 2 < source.length && source[pos + 2].isDigit()))
            ) {
                pos += 2
                while (pos < source.length && source[pos].isDigit()) pos++
            }
            // 允许 1.0f 这类写法
            if (pos < source.length && (source[pos] == 'f' || source[pos] == 'F')) pos++
            return Token(TokenType.NUMBER, source.substring(start, pos).trimEnd('f', 'F'))
        }
        if (c.isLetter() || c == '_') {
            val start = pos
            while (pos < source.length && (source[pos].isLetterOrDigit() || source[pos] == '_' || source[pos] == '.')) pos++
            return Token(TokenType.IDENT, source.substring(start, pos))
        }
        if (c == '\'') {
            val end = source.indexOf('\'', pos + 1)
            val stop = if (end < 0) source.length else end
            val text = source.substring(pos + 1, stop)
            pos = if (end < 0) source.length else end + 1
            return Token(TokenType.STRING, text)
        }
        pos++
        return when (c) {
            '(' -> Token(TokenType.LPAREN, "(")
            ')' -> Token(TokenType.RPAREN, ")")
            ',' -> Token(TokenType.COMMA, ",")
            ';' -> Token(TokenType.SEMICOLON, ";")
            '&', '|', '?', '=', '!', '<', '>' -> {
                val two = if (pos < source.length) "$c${source[pos]}" else ""
                if (two in setOf("&&", "||", "??", "==", "!=", "<=", ">=")) {
                    pos++
                    Token(TokenType.OPERATOR, two)
                } else {
                    Token(TokenType.OPERATOR, c.toString())
                }
            }
            '+', '-', '*', '/', ':' -> Token(TokenType.OPERATOR, c.toString())
            else -> throw MolangParseException("Unexpected character '$c' in molang expression: $source")
        }
    }
}

private class Parser(private val tokens: List<Token>) {
    private var index = 0

    private fun peek(): Token = tokens[index]

    private fun advance(): Token = tokens[index].also { if (it.type != TokenType.END) index++ }

    private fun isOp(text: String): Boolean = peek().type == TokenType.OPERATOR && peek().text == text

    private fun expect(type: TokenType) {
        val token = advance()
        if (token.type != type) throw MolangParseException("Expected $type but found '${token.text}'")
    }

    fun parseProgram(): Node {
        val statements = ArrayList<Node>()
        var sawSemicolon = false
        while (peek().type != TokenType.END) {
            if (peek().type == TokenType.SEMICOLON) {
                advance()
                sawSemicolon = true
                continue
            }
            statements += parseStatement()
            if (peek().type == TokenType.SEMICOLON) {
                sawSemicolon = true
            } else if (peek().type != TokenType.END) {
                throw MolangParseException("Unexpected token '${peek().text}'")
            }
        }
        if (!sawSemicolon && statements.size == 1) {
            return statements[0].let { if (it is Node.Return) it.value else it }
        }
        return Node.Program(statements)
    }

    private fun parseStatement(): Node {
        val token = peek()
        if (token.type == TokenType.IDENT && token.text.equals("return", ignoreCase = true)) {
            advance()
            return Node.Return(parseExpression())
        }
        if (token.type == TokenType.IDENT && index + 1 < tokens.size &&
            tokens[index + 1].type == TokenType.OPERATOR && tokens[index + 1].text == "="
        ) {
            advance()
            advance()
            return Node.Assign(MolangScope.normalize(token.text), parseExpression())
        }
        return parseExpression()
    }

    private fun parseExpression(): Node = parseTernary()

    private fun parseTernary(): Node {
        val condition = parseCoalesce()
        if (isOp("?")) {
            advance()
            val whenTrue = parseTernary()
            if (isOp(":")) {
                advance()
                return Node.Ternary(condition, whenTrue, parseTernary())
            }
            return Node.Ternary(condition, whenTrue, null)
        }
        return condition
    }

    private fun parseCoalesce(): Node {
        var left = parseOr()
        while (isOp("??")) {
            advance()
            left = Node.Binary("??", left, parseOr())
        }
        return left
    }

    private fun parseOr(): Node {
        var left = parseAnd()
        while (isOp("||")) {
            advance()
            left = Node.Binary("||", left, parseAnd())
        }
        return left
    }

    private fun parseAnd(): Node {
        var left = parseEquality()
        while (isOp("&&")) {
            advance()
            left = Node.Binary("&&", left, parseEquality())
        }
        return left
    }

    private fun parseEquality(): Node {
        var left = parseComparison()
        while (isOp("==") || isOp("!=")) {
            val op = advance().text
            left = Node.Binary(op, left, parseComparison())
        }
        return left
    }

    private fun parseComparison(): Node {
        var left = parseAdditive()
        while (isOp("<") || isOp("<=") || isOp(">") || isOp(">=")) {
            val op = advance().text
            left = Node.Binary(op, left, parseAdditive())
        }
        return left
    }

    private fun parseAdditive(): Node {
        var left = parseMultiplicative()
        while (isOp("+") || isOp("-")) {
            val op = advance().text
            left = fold(Node.Binary(op, left, parseMultiplicative()))
        }
        return left
    }

    private fun parseMultiplicative(): Node {
        var left = parseUnary()
        while (isOp("*") || isOp("/")) {
            val op = advance().text
            left = fold(Node.Binary(op, left, parseUnary()))
        }
        return left
    }

    private fun parseUnary(): Node {
        if (isOp("-")) {
            advance()
            val operand = parseUnary()
            return if (operand is Node.Num) Node.Num(-operand.value) else Node.Unary('-', operand)
        }
        if (isOp("!")) {
            advance()
            return Node.Unary('!', parseUnary())
        }
        if (isOp("+")) {
            advance()
            return parseUnary()
        }
        return parsePrimary()
    }

    private fun parsePrimary(): Node {
        val token = advance()
        return when (token.type) {
            TokenType.NUMBER -> Node.Num(token.text.toDoubleOrNull() ?: throw MolangParseException("Bad number '${token.text}'"))
            TokenType.STRING -> Node.Num(0.0)
            TokenType.LPAREN -> {
                val inner = parseExpression()
                expect(TokenType.RPAREN)
                inner
            }
            TokenType.IDENT -> {
                val name = MolangScope.normalize(token.text)
                when {
                    name == "true" -> Node.Num(1.0)
                    name == "false" -> Node.Num(0.0)
                    peek().type == TokenType.LPAREN -> {
                        advance()
                        val args = ArrayList<Node>()
                        if (peek().type != TokenType.RPAREN) {
                            args += parseExpression()
                            while (peek().type == TokenType.COMMA) {
                                advance()
                                args += parseExpression()
                            }
                        }
                        expect(TokenType.RPAREN)
                        Node.Call(name, args)
                    }
                    Node.CONSTANTS.containsKey(name) -> Node.Num(Node.CONSTANTS.getValue(name))
                    else -> Node.Var(name)
                }
            }
            else -> throw MolangParseException("Unexpected token '${token.text}'")
        }
    }

    /** 两侧都是常量时提前计算 */
    private fun fold(node: Node.Binary): Node {
        if (node.left is Node.Num && node.right is Node.Num) {
            return Node.Num(node.eval(MolangScope()))
        }
        return node
    }
}
