> Parte das regras do projeto. O índice, a hierarquia dos documentos e o que vale em qualquer tarefa estão no
> [`AGENTS.md`](../AGENTS.md).

# Versionamento

A versão fica em `pom.xml` `<version>`, no formato **`MAJOR.MINOR.PATCH.BUILD`**. A classificação considera o **impacto para o usuário**, não a quantidade de arquivos modificados:

- **MAJOR** - mudança incompatível ou arquitetural profunda. Incrementa MAJOR, zera MINOR e PATCH, incrementa BUILD.
- **MINOR** - nova funcionalidade compatível. Incrementa MINOR, zera PATCH, incrementa BUILD.
- **PATCH** - correção de bug ou pequena melhoria. Incrementa PATCH e BUILD.
- **BUILD** - contador histórico sempre crescente. Refatoração, teste, doc interna ou config sem mudança de comportamento público sobem **só o BUILD**.

Quando e como aplicar:

- Alterar a versão **uma única vez por tarefa**, **só depois** da implementação concluída e revisada, e apenas se houve alteração real no repositório - nunca para análise ou diagnóstico puro.
- Rodar os testes aplicáveis **antes**; se falharem por causa da mudança, **não** incrementar. Se o ambiente não permitir rodar os testes, avisar e ainda assim incrementar se a implementação estiver concluída e revisada.
- Ao concluir, informar: versão anterior, versão nova e o motivo da classificação.

---

# README

O README representa o **estado atual** do projeto - é onde vivem métricas, cobertura, versão, funcionalidades, stack e requisitos. Sempre atualizar quando houver mudança em funcionalidades, arquitetura pública, stack, requisitos ou cobertura.

Cobertura: ao final de todo build que rode a suíte completa (`mvn test`/`verify`), atualizar o bloco de qualidade do README com os valores do `QualitySummary` (contagem de testes e métricas JaCoCo). Não deixar os números defasados - são a referência pública de qualidade e devem refletir o último build local limpo.

**Sem data em métrica recorrente.** Blocos de métrica que se refazem a cada build (cobertura, contagem de testes, mutation score/PIT) **não levam data** - rotular como "última execução" / "most recent run", nunca "gerado em `<data>`". Uma data carimbada numa métrica recorrente vira débito imediato: envelhece no build seguinte e sugere defasagem mesmo quando os números estão atuais. **Exceção - datas de evento histórico único** (quando algo aconteceu, não um estado que se repete: ex.: o squash de migração "em 2026-07-12") **permanecem**, pois registram um fato pontual, não uma métrica.