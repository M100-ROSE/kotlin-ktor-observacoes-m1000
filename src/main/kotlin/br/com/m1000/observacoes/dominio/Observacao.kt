package br.com.m1000.observacoes.dominio

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import java.util.UUID

/**
 * Dominio PURO do diario de observacoes astronomicas (sem Ktor, sem I/O).
 *
 * Um registro e um relato manual de quem observou o ceu numa noite:
 * o alvo (ex.: "Jupiter", "Nebulosa de Orion"), o instrumento usado,
 * a magnitude limite alcancada (magLim: maior = ceu mais escuro/limpo)
 * e o seeing (1-5: 5 = atmosfera calma, imagem estavel).
 */

// ---------------------------------------------------------------------------
// Tipos de alvo
// ---------------------------------------------------------------------------

enum class TipoAlvo(val valor: String) {
    PLANETA("planeta"),
    ESTRELA("estrela"),
    NEBULOSA("nebulosa"),
    COMETA("cometa"),
    CHUVA_DE_METEOROS("chuvaDeMeteoros"),
    LUA("lua");

    companion object {
        fun fromValor(valor: String): TipoAlvo? = entries.firstOrNull { it.valor == valor.trim() }

        fun valores(): List<String> = entries.map { it.valor }
    }
}

// ---------------------------------------------------------------------------
// Modelos
// ---------------------------------------------------------------------------

/** Corpo do POST /observacoes (sem id: gerado no servidor). */
@Serializable
data class NovaObservacao(
    val alvo: String,
    val tipoAlvo: String,
    val instrumento: String,
    val magnitudeLimite: Double,
    val seeing: Int,
    val dataHora: String,
    val notas: String? = null,
)

/** Registro persistido (arquivo JSON). Nao guarda qualidade: ela e derivada. */
@Serializable
data class Observacao(
    val id: String,
    val alvo: String,
    val tipoAlvo: String,
    val instrumento: String,
    val magnitudeLimite: Double,
    val seeing: Int,
    val dataHora: String,
    val notas: String? = null,
)

/**
 * Resposta da API: a observacao + campos derivados.
 * `qualidade` e `notaQualidade` sao CALCULADOS de seeing+magnitudeLimite,
 * nunca sao persistidos nem aceitos na entrada.
 */
@Serializable
data class ObservacaoResposta(
    val id: String,
    val alvo: String,
    val tipoAlvo: String,
    val instrumento: String,
    val magnitudeLimite: Double,
    val seeing: Int,
    val dataHora: String,
    val notas: String? = null,
    val qualidade: String,
    val notaQualidade: Double,
) {
    companion object {
        fun de(observacao: Observacao): ObservacaoResposta = ObservacaoResposta(
            id = observacao.id,
            alvo = observacao.alvo,
            tipoAlvo = observacao.tipoAlvo,
            instrumento = observacao.instrumento,
            magnitudeLimite = observacao.magnitudeLimite,
            seeing = observacao.seeing,
            dataHora = observacao.dataHora,
            notas = observacao.notas,
            qualidade = classificarQualidade(observacao.seeing, observacao.magnitudeLimite),
            notaQualidade = notaQualidade(observacao.seeing, observacao.magnitudeLimite),
        )
    }
}

// ---------------------------------------------------------------------------
// Validacao
// ---------------------------------------------------------------------------

/**
 * Valida e normaliza uma [NovaObservacao] (trim; notas em branco viram null).
 * @throws IllegalArgumentException com mensagem em pt-BR (a API mapeia para 400).
 */
fun validar(entrada: NovaObservacao): NovaObservacao {
    val alvo = entrada.alvo.trim()
    require(alvo.isNotBlank()) { "alvo é obrigatório" }

    val instrumento = entrada.instrumento.trim()
    require(instrumento.isNotBlank()) { "instrumento é obrigatório" }

    val tipoAlvo = entrada.tipoAlvo.trim()
    require(TipoAlvo.fromValor(tipoAlvo) != null) {
        "tipoAlvo inválido: '$tipoAlvo'. Valores aceitos: ${TipoAlvo.valores().joinToString(", ")}"
    }

    require(!entrada.magnitudeLimite.isNaN() && entrada.magnitudeLimite in 0.0..12.0) {
        "magnitudeLimite deve estar entre 0 e 12 (recebido: ${entrada.magnitudeLimite})"
    }

    require(entrada.seeing in 1..5) {
        "seeing deve estar entre 1 e 5 (recebido: ${entrada.seeing})"
    }

    val dataHora = entrada.dataHora.trim()
    require(dataHora.isNotBlank()) { "dataHora é obrigatória" }
    parseDataHora(dataHora) // lanca IllegalArgumentException se nao for ISO-8601

    return entrada.copy(
        alvo = alvo,
        tipoAlvo = tipoAlvo,
        instrumento = instrumento,
        magnitudeLimite = entrada.magnitudeLimite,
        seeing = entrada.seeing,
        dataHora = dataHora,
        notas = entrada.notas?.trim()?.takeIf { it.isNotBlank() },
    )
}

/** Converte a entrada validada em registro persistivel com id novo. */
fun NovaObservacao.paraObservacao(id: String = UUID.randomUUID().toString()): Observacao = Observacao(
    id = id,
    alvo = alvo,
    tipoAlvo = tipoAlvo,
    instrumento = instrumento,
    magnitudeLimite = magnitudeLimite,
    seeing = seeing,
    dataHora = dataHora,
    notas = notas,
)

// ---------------------------------------------------------------------------
// Datas (ISO-8601)
// ---------------------------------------------------------------------------

/**
 * Faz parse de uma data-hora ISO-8601 aceitando offset ("2026-01-15T21:30:00-03:00"),
 * UTC ("2026-01-15T00:30:00Z") ou local ("2026-01-15T21:30:00", tratada como UTC
 * apenas para comparacao).
 * @throws IllegalArgumentException se o texto nao for uma data-hora ISO-8601 valida.
 */
fun parseDataHora(texto: String): Instant {
    val limpo = texto.trim()
    try {
        return OffsetDateTime.parse(limpo).toInstant()
    } catch (_: DateTimeParseException) {
        // tenta os proximos formatos
    }
    try {
        return Instant.parse(limpo)
    } catch (_: DateTimeParseException) {
        // tenta o proximo formato
    }
    try {
        return LocalDateTime.parse(limpo).toInstant(ZoneOffset.UTC)
    } catch (_: DateTimeParseException) {
        throw IllegalArgumentException(
            "dataHora inválida: '$texto'. Use ISO-8601, ex.: 2026-01-15T21:30:00-03:00"
        )
    }
}

// ---------------------------------------------------------------------------
// Classificacao de qualidade da noite/observacao
// ---------------------------------------------------------------------------
//
// Tabela de classificacao (regras aplicadas NESSA ORDEM, a primeira que casa vence):
//
//   #  Condicao                                          Qualidade     Justificativa
//   1  seeing <= 2                                      "ruim"        atmosfera turbulenta:
//                                                                    nao compensa magLim alto
//   2  seeing >= 4 e magnitudeLimite >= 5.5             "excelente"   ar calmo + ceu escuro
//   3  seeing >= 3 e magnitudeLimite >= 4.5             "boa"         bom ar e ceu razoavel
//   4  seeing >= 3 e magnitudeLimite >= 3.0             "regular"     observavel, com limitacoes
//   5  qualquer outro caso                              "ruim"        ceu claro demais (magLim < 3.0)
//
// Exemplos:
//   seeing=5, magLim=6.0  -> excelente      seeing=3, magLim=5.0 -> boa
//   seeing=4, magLim=4.0  -> regular        seeing=1, magLim=7.0 -> ruim (seeing manda)
//   seeing=5, magLim=2.0  -> ruim (magLim baixa demais, mesmo com ar calmo)

fun classificarQualidade(seeing: Int, magnitudeLimite: Double): String = when {
    seeing <= 2 -> "ruim"
    seeing >= 4 && magnitudeLimite >= 5.5 -> "excelente"
    seeing >= 3 && magnitudeLimite >= 4.5 -> "boa"
    seeing >= 3 && magnitudeLimite >= 3.0 -> "regular"
    else -> "ruim"
}

/**
 * Nota numerica de qualidade para ranquear "melhores noites":
 * nota = seeing * 10 + magnitudeLimite  (faixa possivel: 10.0 a 62.0).
 * O seeing pesa mais que a magnitude porque atmosfera calma e o fator
 * que o observador nao controla e que mais arruina uma sessao.
 */
fun notaQualidade(seeing: Int, magnitudeLimite: Double): Double = seeing * 10.0 + magnitudeLimite

/** Nivel ordenado das qualidades (para comparar "melhor noite"). */
fun nivelQualidade(qualidade: String): Int = when (qualidade) {
    "excelente" -> 4
    "boa" -> 3
    "regular" -> 2
    "ruim" -> 1
    else -> 0
}

// ---------------------------------------------------------------------------
// Resumos e rankings (funcoes puras sobre a lista de observacoes)
// ---------------------------------------------------------------------------

@Serializable
data class ResumoInstrumento(
    val instrumento: String,
    val total: Int,
    val porTipo: Map<String, Int>,
    val mediaMagnitudeLimite: Double,
    val mediaSeeing: Double,
    val melhorQualidade: String?,
    val melhorAlvo: String?,
    val melhorNota: Double,
)

@Serializable
data class ResumoGeral(
    val total: Int,
    val porTipo: Map<String, Int>,
    val porInstrumento: Map<String, Int>,
    val mediaMagnitudeLimite: Double,
    val melhorQualidade: String?,
    val melhorAlvo: String?,
    val melhoresObservacoes: List<ObservacaoResposta>,
)

/** Contagem por tipo de alvo, incluindo zero para os tipos sem registro. */
fun resumoPorTipo(observacoes: List<Observacao>): Map<String, Int> {
    val contagem = TipoAlvo.valores().associateWith { 0 }.toMutableMap()
    observacoes.forEach { obs -> contagem[obs.tipoAlvo] = (contagem[obs.tipoAlvo] ?: 0) + 1 }
    return contagem
}

/** Contagem por instrumento, com o nome como foi digitado na primeira ocorrencia. */
fun resumoPorInstrumento(observacoes: List<Observacao>): Map<String, Int> =
    observacoes.groupingBy { it.instrumento.trim() }.eachCount().toSortedMap()

fun mediaMagnitudeLimite(observacoes: List<Observacao>): Double =
    if (observacoes.isEmpty()) 0.0
    else observacoes.map { it.magnitudeLimite }.average()

/**
 * Top observacoes ("melhores noites") pela nota de qualidade (decrescente);
 * empate: observacao mais recente primeiro.
 */
fun melhoresObservacoes(observacoes: List<Observacao>, limite: Int = 5): List<Observacao> =
    observacoes.sortedWith(
        compareByDescending<Observacao> { notaQualidade(it.seeing, it.magnitudeLimite) }
            .thenByDescending { parseDataHora(it.dataHora) }
    ).take(limite.coerceAtLeast(0))

/**
 * Resumo de UM instrumento (busca sem diferenciar maiusculas/minusculas).
 * Retorna null se nao houver nenhuma observacao com esse instrumento.
 */
fun resumoDoInstrumento(observacoes: List<Observacao>, nome: String): ResumoInstrumento? {
    val alvo = nome.trim()
    if (alvo.isBlank()) return null
    val doInstrumento = observacoes.filter { it.instrumento.trim().equals(alvo, ignoreCase = true) }
    if (doInstrumento.isEmpty()) return null

    val melhor = melhoresObservacoes(doInstrumento, limite = 1).first()
    return ResumoInstrumento(
        instrumento = melhor.instrumento.trim(),
        total = doInstrumento.size,
        porTipo = resumoPorTipo(doInstrumento),
        mediaMagnitudeLimite = mediaMagnitudeLimite(doInstrumento),
        mediaSeeing = doInstrumento.map { it.seeing }.average(),
        melhorQualidade = classificarQualidade(melhor.seeing, melhor.magnitudeLimite),
        melhorAlvo = melhor.alvo,
        melhorNota = notaQualidade(melhor.seeing, melhor.magnitudeLimite),
    )
}

/** Resumo geral do diario (total, por tipo/instrumento, media e melhor noite). */
fun resumoGeral(observacoes: List<Observacao>): ResumoGeral {
    val melhor = melhoresObservacoes(observacoes, limite = 1).firstOrNull()
    return ResumoGeral(
        total = observacoes.size,
        porTipo = resumoPorTipo(observacoes),
        porInstrumento = resumoPorInstrumento(observacoes),
        mediaMagnitudeLimite = mediaMagnitudeLimite(observacoes),
        melhorQualidade = melhor?.let { classificarQualidade(it.seeing, it.magnitudeLimite) },
        melhorAlvo = melhor?.alvo,
        melhoresObservacoes = melhoresObservacoes(observacoes).map { ObservacaoResposta.de(it) },
    )
}
