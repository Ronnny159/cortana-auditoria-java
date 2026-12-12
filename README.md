
# 🤖 Cortana - Auditoría de Código Java con IA Local

Sistema de escritorio que realiza auditorías automáticas de código fuente Java utilizando inteligencia artificial local (Ollama + Qwen2.5-Coder), garantizando la privacidad de los datos según la Ley 1581 de 2012 de Colombia.

## ✨ Características
- ✅ Auditoría automática de código Java
- ✅ IA 100% local (sin enviar datos a la nube)
- ✅ Informes técnicos estructurados
- ✅ Base de datos SQLite para persistencia
- ✅ Cumplimiento Ley 1581 de 2012

## 🛠️ Requisitos
- Java 17+
- Maven 3.8+
- Ollama (https://ollama.com)
- Modelo: `qwen2.5-coder:7b-instruct-q4_K_M`
- 16GB RAM recomendados

## 🚀 Instalación

1. Clonar el repositorio:
```bash
git clone https://github.com/[TU-USUARIO]/cortana-auditoria-java.git
```

2. Instalar Ollama y el modelo:
```bash
ollama pull qwen2.5-coder:7b-instruct-q4_K_M
```

3. Compilar y ejecutar:
```bash
mvn clean install
mvn exec:java -Dexec.mainClass="com.cortana.App"
```

## 📚 Documentación
- [Propuesta de Investigación](docs/PROPUESTA_INVESTIGACION.md)
- [Alcance del MVP](docs/ALCANCE_MVP.md)
- [Arquitectura del Sistema](docs/ARQUITECTURA.md)

## 📄 Licencia
MIT License. Ver [LICENSE](LICENSE) para más detalles.
```