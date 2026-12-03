package com.bacheagdl.app

data class Reporte(val uid: String = "", val ubicacion: String = "", val descripcion: String = "", val latitud: Double = 0.0, val longitud: Double = 0.0, val foto: String = "", val estado: String = "Reportado", val fecha: Long = 0, val actualizado: Long = 0, val historial: Map<String, Long> = emptyMap())
