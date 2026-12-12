# 🎯 Alcance del MVP - Versión Alfa-01

## Visión del Producto
Cortana es un asistente de IA local que audita código Java de forma automática, generando informes técnicos estructurados sin que el código salga nunca del equipo del usuario.

## Requerimientos Funcionales (MVP)

| ID | Requerimiento | Prioridad | Estado |
|----|---------------|-----------|--------|
| RF-01 | Seleccionar directorio con archivos `.java` | Alta | ⏳ Pendiente |
| RF-02 | Leer contenido de cada archivo Java | Alta | ⏳ Pendiente |
| RF-03 | Calcular hash SHA-256 del archivo para detectar cambios | Media | ⏳ Pendiente |
| RF-04 | Enviar código a Ollama (Qwen2.5-Coder-7B) vía API REST | Alta | ⏳ Pendiente |
| RF-05 | Recibir respuesta JSON y extraer informe | Alta | ⏳ Pendiente |
| RF-06 | Mostrar informe en consola (Alfa-01) | Alta | ⏳ Pendiente |
| RF-07 | Guardar informe en base de datos SQLite | Media | ⏳ Pendiente |
| RF-08 | Consultar informes anteriores por archivo | Baja | ⏳ Pendiente |

## Requerimientos No Funcionales

| ID | Requerimiento | Prioridad | Estado |
|----|---------------|-----------|--------|
| RNF-01 | 100% local (sin conexión a internet tras descargar modelo) | Alta | ⏳ Pendiente |
| RNF-02 | Desarrollado en Java 17+ con Maven | Alta | ⏳ Pendiente |
| RNF-03 | Respuesta del modelo en máximo 60 segundos por archivo | Media | ⏳ Pendiente |
| RNF-04 | Base de datos SQLite con índices para búsqueda rápida | Media | ⏳ Pendiente |
| RNF-05 | Manejo de excepciones sin crasheos | Alta | ⏳ Pendiente |
| RNF-06 | Cumplimiento Ley 1581 de 2012 (datos nunca salen del equipo) | Alta | ⏳ Pendiente |

## Fuera del Alcance (Versiones Futuras)

| Característica | Versión Planeada |
|----------------|------------------|
| Interfaz gráfica Swing | v1.0 (Beta) |
| Base de datos vectorial (RAG) | v2.0 |
| Soporte multi-lenguaje (Python, JS) | v1.5 |
| Empaquetado Docker | v2.0 |
| Multi-usuario | v3.0 |
| Fine-tuning de modelo | v4.0 |

## Criterios de Éxito del MVP
- [ ] El sistema audita al menos 10 archivos Java en menos de 10 minutos
- [ ] Los informes contienen: puntuación, errores críticos y mejoras sugeridas
- [ ] No se envía ningún dato a servidores externos
- [ ] Los informes persisten en SQLite y son consultables
- [ ] El sistema funciona en Windows 10/11 con 16GB RAM