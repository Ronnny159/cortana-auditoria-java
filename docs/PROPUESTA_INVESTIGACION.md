# PROPUESTA DE INVESTIGACIÓN

## Título
Viabilidad e implementación de modelos de inteligencia artificial local para auditoría de código y capacitación corporativa en empresas colombianas.

## Objetivo General
Analizar la viabilidad e implementación de modelos de inteligencia artificial local para auditoría de código y capacitación corporativa en empresas colombianas.

## Objetivos Específicos
1. **Analizar** los requisitos de infraestructura, normativa de privacidad y costos asociados al despliegue de modelos de inteligencia artificial local en el entorno empresarial colombiano.
2. **Diseñar** un prototipo de sistema de auditoría de código automatizado y seguro, basado en modelos de lenguaje de código abierto y bases de datos vectoriales.
3. **Evaluar** el impacto de los programas de capacitación en español sobre el uso de inteligencia artificial local en la adopción tecnológica de desarrolladores y empresas.

## Planteamiento del Problema
La adopción de la inteligencia artificial generativa en el desarrollo de software ha crecido exponencialmente a nivel global, impulsando la automatización de tareas críticas como la revisión y auditoría de código. Sin embargo, la mayoría de las soluciones comerciales actuales dependen de APIs en la nube, lo que implica enviar código fuente propietario y datos sensibles a servidores externos. En Colombia, esta práctica entra en conflicto directo con la Ley 1581 de 2012, que regula estrictamente el tratamiento de datos personales y la confidencialidad de la información corporativa.

Paralelamente, existe una brecha significativa en la formación técnica local. La documentación y los recursos educativos sobre el despliegue de modelos de inteligencia artificial local se encuentran predominantemente en inglés, limitando su adopción por parte de desarrolladores y pymes colombianas.

**Formulación del Problema:**
¿De qué manera la implementación de modelos de inteligencia artificial local garantiza la privacidad de los datos, optimiza la auditoría de código y facilita la capacitación corporativa en el contexto empresarial y normativo colombiano?

## Justificación
A nivel global, la tendencia tecnológica se desplaza desde la computación en la nube hacia el procesamiento en el borde (Edge Computing) y la inteligencia artificial local. Investigaciones recientes indican que el despliegue de Modelos de Lenguaje Grande (LLMs) en infraestructura local reduce la latencia, elimina costos de transmisión y mitiga riesgos de ciberseguridad (Zhao et al., 2023).

En el contexto colombiano, la Ley 1581 de 2012 establece sanciones severas para organizaciones que transfieran datos sensibles a jurisdicciones con niveles de protección insuficientes. Por lo tanto, las empresas requieren soluciones de IA que operen 100% *on-premise*.

## Avance del prototipo (Cortana)

El prototipo desarrollado en este repositorio corresponde a la parte de auditoría de código del objetivo específico 2. Su estado actual, documentado en diciembre de 2026, es el siguiente:

| Componente | Estado | Evidencia |
|------------|--------|-----------|
| Modelo de IA local | ✅ Implementado | Ollama en `localhost:11434` con el modelo `qwen2.5-coder:7b-instruct-q4_K_M` y la API REST `/api/generate`. |
| Privacidad del procesamiento | ✅ Implementado | El cliente envía el código únicamente al Ollama local; no consume APIs externas ni servicios en la nube. |
| Auditoría automática de Java | ✅ Implementado | Recorrido recursivo de archivos `.java`, exclusión de directorios generados, hash SHA-256, informe JSON validado y hallazgos con severidad, línea, descripción y recomendación. |
| Persistencia local | ✅ Implementado | SQLite con tablas normalizadas, índices, DAO, transacciones atómicas, caché por hash/modelo/prompt y consultas con JOIN. |
| Interfaz de usuario | ✅ Implementado | Aplicación Swing con selección de proyecto, auditoría en segundo plano (`SwingWorker`), historial visual, streaming de hallazgos, cancelación y visualización de detalles. |
| Rendimiento y escalabilidad | ✅ Implementado y medido | Segunda auditoría en menos de 10 segundos gracias a la caché; 25 archivos en 7:30 y 50 archivos en 10:40 en un portátil con RTX 3050 Laptop de 6 GB; historial y detalle resueltos con JOIN. |
| Pruebas automatizadas | ✅ Implementado | 89 pruebas unitarias y de persistencia; 0 fallos, 0 errores y 1 prueba omitida por falta de enlaces simbólicos en el entorno. |
| Base de datos vectorial (RAG) | ⏳ Pendiente | Prevista para v2.0. El MVP usa SQLite relacional con índices y caché; todavía no hay búsqueda vectorial. |
| Capacitación y evaluación | ⏳ Pendiente | Corresponde al objetivo específico 3: programas de capacitación en español y medición de su impacto en la adopción. |

El prototipo permite validar técnicamente la viabilidad del despliegue local con un modelo de código abierto y almacenamiento en el equipo del usuario. La evaluación empírica con desarrolladores y empresas, la base vectorial, la capacitación y la medición del impacto quedan como trabajo futuro de la investigación.

## Conclusiones

### Marco Económico
La implementación de IA local reduce drásticamente los costos operativos recurrentes al eliminar suscripciones a APIs de terceros, abriendo un nicho de mercado para consultores tecnológicos especializados.

### Marco Social
La producción de contenido educativo en español democratiza el acceso al conocimiento tecnológico, reduciendo la brecha digital y la dependencia del inglés técnico.

### Marco Profesional
Dominar el despliegue de modelos de lenguaje local eleva el perfil profesional hacia roles de alta especialización en privacidad y ética de IA.

## Referencias
- Congreso de la República de Colombia. (2012). *Ley 1581 de 2012*. Diario Oficial No. 48.587.
- Gartner. (2024). *Top Strategic Technology Trends: AI Agents and Edge AI*.
- Zhao, W. X. et al. (2023). *A Survey of Large Language Models*. arXiv:2303.18223.