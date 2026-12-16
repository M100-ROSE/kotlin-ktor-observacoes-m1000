package br.com.m1000.observacoes.persistencia

import br.com.m1000.observacoes.dominio.Observacao
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Persistencia simples em arquivo JSON (env DADOS_JSON, padrao dados.json).
 * Toda escrita regrava o arquivo inteiro (o diario e pequeno, uma escrita
 * por POST e suficiente e evita estado parcial).
 */
class RepositorioObservacoes(private val caminho: Path) {

    private val lock = Any()
    private val observacoes: MutableList<Observacao> = carregar()

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    fun listar(): List<Observacao> = synchronized(lock) { observacoes.toList() }

    fun buscarPorId(id: String): Observacao? = synchronized(lock) {
        observacoes.firstOrNull { it.id == id }
    }

    fun adicionar(observacao: Observacao): Observacao = synchronized(lock) {
        observacoes.add(observacao)
        salvar()
        observacao
    }

    private fun carregar(): MutableList<Observacao> {
        if (!Files.exists(caminho)) return mutableListOf()
        val texto = Files.readString(caminho).trim()
        if (texto.isEmpty()) return mutableListOf()
        return json.decodeFromString<List<Observacao>>(texto).toMutableList()
    }

    private fun salvar() {
        val pai = caminho.toAbsolutePath().parent
        if (pai != null) Files.createDirectories(pai)
        // Escreve num temporario e move por cima: nunca deixa arquivo truncado.
        val temporario = caminho.resolveSibling(caminho.fileName.toString() + ".tmp")
        Files.writeString(temporario, json.encodeToString(observacoes.toList()))
        Files.move(temporario, caminho, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
