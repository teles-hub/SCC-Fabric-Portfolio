# SCC Fabric — port não oficial

**Port independente e não oficial do SCC (Super Cool Calculator) para Minecraft 1.21.1 / Fabric, em Java 21.**

> Versão em inglês: [README.en.md](README.en.md).

O SCC original foi criado por **XxRonaldxX** para NeoForge e é distribuído sob a licença MIT. Este repositório publica o port do SCC 1.7.1 para Fabric, incluindo redes de cabos, armazenamento, terminais, análise de receitas e a infraestrutura de autocrafting.

## Alvo

- Minecraft 1.21.1
- Fabric Loader 0.19.5 + Fabric API 0.116.18
- Cobblemon 1.8.4
- Cobbleverse 1.8.0
- Java 21

## O que tem

- Calculadora de receitas e planejador de craft com árvore de dependências.
- Rede de cabos, armazenamentos (item, fluido, energia, químico, source, soul), terminais, requester, antena wireless e conectores.
- Calculation Crafter, Great Crafter multibloco (big 3×3 e huge 5×5), Star Quarry, máquinas de processamento e integrações de bancada (fornalha, pot Cobblemon, composter, stone saw, smithing, entre outras).
- Interfaces com JEI/EMI/REI/Jade como integrações opcionais; o alvo Cobbleverse usa REI.

## Build

```bash
./gradlew build
```

O JAR sai em `build/libs/`. Uma cópia do build atual está em [`jar/`](jar/).

## Estado e limitações

Port em desenvolvimento sobre a base do SCC 1.7.1. A trilha F de fidelidade revisou todas as classes do escopo contra o original, com veredito registrado por classe: a maioria é adaptada por diferenças de plataforma (Fabric/Cobbleverse), outras são fiéis e as que dependem do subsistema estelar ou de mods ausentes no alvo foram descartadas com motivo.

O gate local e o `gradlew build` estão verdes. **Não houve validação em jogo**: nada é declarado validado no Minecraft sem teste real no cliente.

Esta é uma publicação de código-fonte de um port independente. Não é uma release oficial nem uma continuação autorizada pelo autor original.

## Créditos e licença

- SCC original: XxRonaldxX (MIT).
- Este port: trabalho independente sobre o original, sob a mesma licença MIT ([LICENSE](LICENSE)).
