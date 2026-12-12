# 🏗️ Arquitectura del Sistema

## Visión General
Cortana sigue una arquitectura en **3 capas** con separación clara de responsabilidades:

```
┌─────────────────────────────────────────┐
│         CAPA DE PRESENTACIÓN            │
│   (Interfaz Swing / Consola en Alfa)    │
└─────────────────┬───────────────────────┘
                  │
┌─────────────────▼───────────────────────┐
│          CAPA DE NEGOCIO                │
│  (AuditoriaService, OllamaClient)       │
└─────────────────┬───────────────────────┘
                  │
┌─────────────────▼───────────────────────┐
│          CAPA DE DATOS                  │
│  (SQLite + Patrón DAO)                  │
└─────────────────────────────────────────┘
```

## Paquetes del Proyecto

```
com.cortana
├── presentation/    # UI (Swing en v1.0)
├── business/        # Lógica de auditoría
├── data/            # Acceso a datos (DAO)
├── model/           # Entidades del dominio
└── util/            # Utilidades (Hash, Config)
```

## Componentes Principales

### OllamaClient
- **Responsabilidad:** Comunicarse con la API local de Ollama
- **Tecnología:** Java HttpClient nativo
- **Protocolo:** HTTP POST a `localhost:11434/api/chat`

### AuditoriaService
- **Responsabilidad:** Orquestar el flujo de auditoría
- **Patrón:** Controller (GRASP)

### ArchivoDAO / InformeDAO
- **Responsabilidad:** Persistencia en SQLite
- **Patrón:** DAO (Data Access Object)

## Flujo de Datos
1. Usuario selecciona directorio
2. Sistema lee archivos `.java`
3. Calcula hash SHA-256 de cada archivo
4. Verifica en DB si ya fue auditado
5. Si no, envía código a Ollama
6. Recibe y parsea respuesta JSON
7. Guarda informe en SQLite
8. Muestra resultados al usuario
```

