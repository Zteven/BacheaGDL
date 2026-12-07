package com.bacheagdl.app

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.*
import android.provider.MediaStore
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.util.Base64
import android.view.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.credentials.*
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.*
import com.google.firebase.firestore.*
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {
    private val amarillo = Color.parseColor("#F5C618")
    private val negro = Color.parseColor("#202125")
    private val gris = Color.parseColor("#3A414B")
    private val claro = Color.parseColor("#FFF7D6")
    private val verde = Color.parseColor("#0C7B4E")
    private lateinit var body: LinearLayout
    private lateinit var nav: LinearLayout
    private var auth: FirebaseAuth? = null
    private var db: FirebaseFirestore? = null
    private var listener: ListenerRegistration? = null
    private var statusListener: ListenerRegistration? = null
    private var map: MapView? = null
    private var screen = ""
    private var foto = ""
    private var lat: Double? = null
    private var lon: Double? = null
    private var ubicacion: EditText? = null
    private var descripcion: EditText? = null
    private var preview: ImageView? = null
    private var gpsButton: Button? = null
    private val prefs by lazy { getSharedPreferences("preferencias", MODE_PRIVATE) }
    private val estados = listOf("Reportado", "En revisión", "En atención", "Resuelto")
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap -> bitmap?.let { guardarFoto(it) } }
    private val gallery = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            options.inSampleSize = 1
            while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1200) options.inSampleSize *= 2
            options.inJustDecodeBounds = false
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }?.let { guardarFoto(it) }
        } catch (e: Exception) { aviso("No se pudo abrir la foto") }
    }
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) obtenerUbicacion() else aviso("Se necesita permiso de ubicación")
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        nav = findViewById(R.id.navigation)
        val marca = SpannableString("BacheaGDL")
        marca.setSpan(ForegroundColorSpan(amarillo), 6, 9, 0)
        findViewById<TextView>(R.id.brand).text = marca
        Configuration.getInstance().userAgentValue = packageName
        if (FirebaseApp.initializeApp(this) != null) { auth = FirebaseAuth.getInstance(); db = FirebaseFirestore.getInstance() }
        if (auth?.currentUser != null) entrar() else bienvenida()
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun fondo(color: Int, radius: Int = 12) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun aviso(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun error(e: Exception) = aviso(e.localizedMessage ?: "Ocurrió un error")
    private fun pantalla(nombre: String, menu: Boolean = true) {
        listener?.remove(); listener = null
        map?.onPause(); map?.onDetach(); map = null
        screen = nombre
        val content = findViewById<FrameLayout>(R.id.content)
        content.removeAllViews()
        val root = layoutInflater.inflate(R.layout.screen, content, false)
        content.addView(root)
        body = root.findViewById(R.id.body)
        nav.removeAllViews(); nav.visibility = if (menu) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.brand).visibility = if (nombre == "Bienvenida") View.GONE else View.VISIBLE
        if (menu) listOf("Inicio", "Mapa", "Reportes", "Perfil").forEachIndexed { i, item ->
            val selected = nombre == item
            val tab = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                contentDescription = item
                isSelected = selected
                setOnClickListener { when (item) { "Inicio" -> inicio(); "Mapa" -> mapa(); "Reportes" -> reportes(); else -> perfil() } }
            }
            val icon = object : View(this) {
                override fun onDraw(canvas: Canvas) {
                    super.onDraw(canvas)
                    canvas.save()
                    canvas.scale(width / 24f, height / 24f)
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = if (selected) amarillo else Color.parseColor("#A7AAB0")
                        strokeWidth = 2f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                        style = Paint.Style.STROKE
                    }
                    when (i) {
                        0 -> {
                            val roof = Path().apply { moveTo(3f, 11f); lineTo(12f, 3f); lineTo(21f, 11f) }
                            canvas.drawPath(roof, p); canvas.drawRect(6f, 11f, 18f, 21f, p); canvas.drawRect(10f, 15f, 14f, 21f, p)
                        }
                        1 -> {
                            val pin = Path().apply { moveTo(12f, 22f); cubicTo(2f, 11f, 2f, 3f, 12f, 3f); cubicTo(22f, 3f, 22f, 11f, 12f, 22f); close() }
                            canvas.drawPath(pin, p); canvas.drawCircle(12f, 10f, 2.5f, p)
                        }
                        2 -> {
                            canvas.drawRoundRect(5f, 3f, 19f, 21f, 2f, 2f, p)
                            for (y in listOf(8f, 12f, 16f)) canvas.drawLine(8f, y, 16f, y, p)
                        }
                        else -> { canvas.drawCircle(12f, 7f, 4f, p); canvas.drawRoundRect(4f, 14f, 20f, 22f, 4f, 4f, p) }
                    }
                    canvas.restore()
                }
            }
            tab.addView(icon, LinearLayout.LayoutParams(dp(23), dp(23)))
            val label = TextView(this).apply {
                text = item; textSize = 11f; gravity = Gravity.CENTER
                setTextColor(if (selected) negro else gris)
                if (selected) setTypeface(null, Typeface.BOLD)
            }
            tab.addView(label, LinearLayout.LayoutParams(-1, -2))
            nav.addView(tab, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }
    private fun texto(s: String, size: Int = 14, bold: Boolean = false, color: Int = negro, parent: LinearLayout = body): TextView {
        val t = TextView(this).apply { text = s; textSize = size.toFloat(); setTextColor(color); if (bold) setTypeface(null, Typeface.BOLD); setPadding(0, dp(4), 0, dp(8)) }
        parent.addView(t); return t
    }
    private fun titulo(s: String, sub: String) { texto(s, 25, true); texto(sub, 14, false, gris); espacio() }
    private fun espacio(parent: LinearLayout = body, height: Int = 12) { parent.addView(View(this), LinearLayout.LayoutParams(1, dp(height))) }
    private fun boton(s: String, parent: LinearLayout = body, color: Int = amarillo, action: () -> Unit): Button {
        val b = Button(this).apply {
            text = s; isAllCaps = false; setTextColor(negro); textSize = 14f
            setTypeface(null, Typeface.BOLD)
            background = fondo(color)
            stateListAnimator = null; elevation = 0f
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { action() }
        }
        val p = LinearLayout.LayoutParams(-1, dp(50)); p.bottomMargin = dp(10)
        parent.addView(b, p); return b
    }
    private fun linkTexto(s: String, align: Int = Gravity.CENTER, action: () -> Unit): TextView {
        val t = TextView(this).apply {
            text = s; textSize = 13f; gravity = align; setTextColor(gris)
            setPadding(0, dp(8), 0, dp(12)); setOnClickListener { action() }
        }
        body.addView(t, LinearLayout.LayoutParams(-1, -2)); return t
    }
    private fun primerNombre(): String {
        val name = auth?.currentUser?.displayName?.trim().orEmpty().split(Regex("\\s+")).firstOrNull().orEmpty()
        return if (name.isBlank()) "ciudadano" else name.lowercase(Locale("es", "MX")).replaceFirstChar { it.titlecase(Locale("es", "MX")) }
    }
    private fun campo(hint: String, value: String = "", type: Int = 1): EditText {
        val e = EditText(this).apply { this.hint = hint; setText(value); inputType = type; textSize = 15f; setPadding(dp(14), dp(12), dp(14), dp(12)); background = fondo(Color.WHITE) }
        val p = LinearLayout.LayoutParams(-1, -2); p.bottomMargin = dp(12); body.addView(e, p); return e
    }
    private fun tarjeta(color: Int = Color.WHITE): LinearLayout {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = fondo(color); setPadding(dp(16), dp(14), dp(16), dp(14)) }
        val p = LinearLayout.LayoutParams(-1, -2); p.bottomMargin = dp(12); body.addView(c, p); return c
    }
    private fun bienvenida() {
        pantalla("Bienvenida", false)
        body.setBackgroundColor(claro)
        espacio(height = 26)
        val ilustracion = object : View(this) {
            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val scale = minOf(width / 320f, height / 350f)
                canvas.save()
                canvas.translate((width - 320f * scale) / 2, (height - 350f * scale) / 2)
                canvas.scale(scale, scale)
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.color = amarillo; canvas.drawCircle(160f, 86f, 72f, p)
                p.color = negro; canvas.drawRoundRect(143f, 42f, 177f, 106f, 7f, 7f, p)
                canvas.drawCircle(160f, 122f, 9f, p)
                p.color = gris; canvas.drawRoundRect(5f, 180f, 315f, 345f, 16f, 16f, p)
                p.color = Color.WHITE
                for (y in listOf(195f, 243f, 291f)) canvas.drawRoundRect(155f, y, 165f, y + 32f, 2f, 2f, p)
                p.color = negro; canvas.drawOval(68f, 230f, 154f, 270f, p); canvas.drawOval(205f, 265f, 263f, 293f, p)
                p.color = Color.parseColor("#69727B"); canvas.drawOval(79f, 237f, 143f, 258f, p)
                canvas.restore()
            }
        }.apply { contentDescription = "Señal de precaución y calle con baches" }
        body.addView(ilustracion, LinearLayout.LayoutParams(-1, dp(330)))
        espacio(height = 20)
        titulo("Calles mejores,\nentre todos.", "Reporta baches y da seguimiento.")
        body.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        boton("Comenzar") { login() }
    }
    private fun firebaseListo(): Boolean { if (auth == null) { aviso("Configura Firebase con google-services.json y vuelve a compilar"); return false }; return true }
    private fun login() {
        pantalla("Login", false); espacio(height = 16); titulo("Bienvenido de nuevo", "Ingresa para continuar con tus reportes.")
        texto("CORREO ELECTRÓNICO", 12, true); val correo = campo("correo@ejemplo.com", type = 33)
        texto("CONTRASEÑA", 12, true); val pass = campo("Contraseña", type = 129)
        linkTexto("¿Olvidaste tu contraseña?", Gravity.END) {
            if (firebaseListo() && correo.text.isNotBlank()) auth!!.sendPasswordResetEmail(correo.text.toString().trim()).addOnSuccessListener { aviso("Revisa tu correo") }.addOnFailureListener { error(it) } else aviso("Escribe tu correo")
        }
        boton("Iniciar sesión") {
            if (firebaseListo() && correo.text.isNotBlank() && pass.text.isNotBlank()) auth!!.signInWithEmailAndPassword(correo.text.toString().trim(), pass.text.toString()).addOnSuccessListener { entrar() }.addOnFailureListener { error(it) } else aviso("Completa los datos")
        }
        val googleButton = boton("Continuar con Google", color = Color.WHITE) { google() }
        val g = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.WHITE); cornerRadius = dp(12).toFloat(); setStroke(dp(1), Color.parseColor("#E5E6EA"))
        }
        googleButton.background = g
        linkTexto("¿Aún no tienes cuenta? Regístrate") {
            if (firebaseListo() && correo.text.isNotBlank() && pass.text.length >= 6) auth!!.createUserWithEmailAndPassword(correo.text.toString().trim(), pass.text.toString()).addOnSuccessListener { entrar() }.addOnFailureListener { error(it) } else aviso("Escribe correo y contraseña de al menos 6 caracteres")
        }
        espacio(height = 14)
        texto("BacheaGDL · Proyecto escolar", 12, false, gris).gravity = Gravity.CENTER
    }
    private fun google() {
        if (!firebaseListo()) return
        val id = resources.getIdentifier("default_web_client_id", "string", packageName)
        if (id == 0) { aviso("Falta configurar el cliente de Google en Firebase"); return }
        lifecycleScope.launch {
            try {
                val option = com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption.Builder(getString(id)).build()
                val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
                val result = CredentialManager.create(this@MainActivity).getCredential(this@MainActivity, request)
                val credential = result.credential
                if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
                    auth!!.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).addOnSuccessListener { entrar() }.addOnFailureListener { error(it) }
                } else aviso("No se recibió una cuenta de Google")
            } catch (e: Exception) { error(e) }
        }
    }
    private fun entrar() {
        inicio(); observarEstados()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    private fun misReportes() = db!!.collection("reportes").whereEqualTo("uid", auth!!.currentUser!!.uid)
    private fun inicio() {
        pantalla("Inicio"); titulo("Hola, ${primerNombre()}", "Gracias por ayudar a mejorar Guadalajara.")
        val card = tarjeta(negro)
        texto("¿Encontraste un bache?", 20, true, Color.WHITE, card)
        texto("Ayuda a localizarlo en el mapa.", 14, false, Color.WHITE, card)
        boton("+ Crear nuevo reporte", card) { nuevo() }
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        body.addView(fila, LinearLayout.LayoutParams(-1, -2))
        fun contador(etiqueta: String): TextView {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = fondo(Color.WHITE)
                setPadding(dp(14), dp(14), dp(14), dp(14))
            }
            val p = LinearLayout.LayoutParams(0, dp(100), 1f)
            if (fila.childCount == 0) p.marginEnd = dp(6) else p.marginStart = dp(6)
            fila.addView(box, p)
            val valor = texto("—", 27, true, parent = box)
            texto(etiqueta, 12, false, gris, box)
            return valor
        }
        val total = contador("Reportes enviados")
        val revision = contador("En revisión")
        espacio(height = 20)
        texto("Accesos rápidos", 18, true)
        val acceso = tarjeta().apply { setOnClickListener { mapa() } }
        texto("Ver mapa de baches", 16, true, parent = acceso)
        texto("Consulta los reportes de la ciudad", 13, false, gris, acceso)
        listener = misReportes().addSnapshotListener { snap, e ->
            if (e != null) error(e) else if (snap != null) {
                total.text = snap.size().toString().padStart(2, '0')
                revision.text = snap.documents.count { it.getString("estado") == "En revisión" }.toString().padStart(2, '0')
            }
        }
    }
    private fun nuevo() {
        pantalla("Nuevo", false); titulo("Nuevo reporte", "Ayúdanos a ubicar y documentar el problema.")
        foto = ""; lat = null; lon = null
        texto("UBICACIÓN", 12, true); ubicacion = campo("Calle o dirección del bache")
        gpsButton = boton("Obtener mi ubicación GPS", color = Color.WHITE) { obtenerUbicacion() }
        texto("FOTOGRAFÍA DEL BACHE", 12, true)
        preview = ImageView(this).apply { background = fondo(claro); scaleType = ImageView.ScaleType.FIT_CENTER; contentDescription = "Fotografía del bache" }
        body.addView(preview, LinearLayout.LayoutParams(-1, dp(140)))
        boton("+ Agregar fotografía") { AlertDialog.Builder(this).setItems(arrayOf("Cámara", "Galería")) { _, i -> try { if (i == 0) camera.launch(null) else gallery.launch("image/*") } catch (e: Exception) { error(e) } }.show() }
        texto("DESCRIPCIÓN", 12, true); descripcion = campo("Describe el bache", type = 131073)
        texto("Antes de enviar, revisa la información.", 13, false, gris)
        boton("Enviar reporte") { enviar() }; boton("Cancelar", color = Color.WHITE) { inicio() }
    }
    private fun guardarFoto(bitmap: Bitmap) {
        val factor = minOf(1.0, 640.0 / maxOf(bitmap.width, bitmap.height))
        val small = Bitmap.createScaledBitmap(bitmap, maxOf(1, (bitmap.width * factor).toInt()), maxOf(1, (bitmap.height * factor).toInt()), true)
        val output = ByteArrayOutputStream(); small.compress(Bitmap.CompressFormat.JPEG, 65, output)
        foto = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP); preview?.setImageBitmap(small)
    }
    private fun obtenerUbicacion() {
        if (screen != "Nuevo") return
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)); return
        }
        try {
            gpsButton?.text = "Buscando ubicación…"
            LocationServices.getFusedLocationProviderClient(this).getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token).addOnSuccessListener { loc ->
                if (screen != "Nuevo") return@addOnSuccessListener
                if (loc == null) { gpsButton?.text = "Reintentar GPS"; aviso("Activa la ubicación e inténtalo de nuevo"); return@addOnSuccessListener }
                lat = loc.latitude; lon = loc.longitude; gpsButton?.text = "Ubicación obtenida ✓"
                if (ubicacion?.text.isNullOrBlank()) ubicacion?.setText(String.format(Locale.US, "%.5f, %.5f", lat, lon))
            }.addOnFailureListener { gpsButton?.text = "Reintentar GPS"; error(it) }
        } catch (e: SecurityException) { error(e) }
    }
    private fun enviar() {
        val lugar = ubicacion?.text.toString().trim(); val desc = descripcion?.text.toString().trim()
        if (lugar.isBlank() || desc.isBlank() || foto.isBlank() || lat == null || lon == null) { aviso("Completa ubicación GPS, dirección, foto y descripción"); return }
        if (foto.length >= 700000) { aviso("La foto es demasiado grande"); return }
        AlertDialog.Builder(this).setTitle("Confirmar reporte").setMessage("$lugar\n$desc").setNegativeButton("Cancelar", null).setPositiveButton("Enviar") { _, _ ->
            val now = System.currentTimeMillis()
            val report = Reporte(auth!!.currentUser!!.uid, lugar, desc, lat!!, lon!!, foto, "Reportado", now, now, mapOf("Reportado" to now))
            db!!.collection("reportes").add(report).addOnSuccessListener {
                notificar("Reporte recibido", lugar)
                if (prefs.getBoolean("avisos", true)) MediaPlayer.create(this, R.raw.confirmacion)?.apply { setOnCompletionListener { it.release() }; start() }
                aviso("Reporte enviado"); seguimiento(it.id)
            }.addOnFailureListener { error(it) }
        }.show()
    }
    private fun reportes(filtro: String = "Todos") {
        pantalla("Reportes"); titulo("Mis reportes", "Consulta el estado de lo que has enviado.")
        val row = LinearLayout(this); body.addView(row)
        listOf("Todos", "En revisión", "Resueltos").forEach { f ->
            val b = Button(this).apply { text = f; textSize = 11f; isAllCaps = false; stateListAnimator = null; elevation = 0f; setTextColor(negro); background = fondo(if (f == filtro) amarillo else Color.WHITE); setOnClickListener { reportes(f) } }
            val p = LinearLayout.LayoutParams(0, dp(44), 1f); p.marginEnd = dp(4); row.addView(b, p)
        }
        espacio(); val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; body.addView(lista)
        listener = misReportes().addSnapshotListener { snap, e ->
            if (e != null) { error(e); return@addSnapshotListener }; lista.removeAllViews()
            val docs = snap?.documents.orEmpty().filter { filtro == "Todos" || it.getString("estado") == if (filtro == "Resueltos") "Resuelto" else filtro }.sortedByDescending { it.getLong("fecha") ?: 0 }
            if (docs.isEmpty()) texto("No hay reportes para mostrar.", parent = lista)
            docs.forEach { doc ->
                val item = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = fondo(Color.WHITE); setPadding(dp(14), dp(12), dp(14), dp(12)); setOnClickListener { seguimiento(doc.id) } }
                texto(doc.getString("ubicacion") ?: "Bache", 17, true, parent = item); texto("Registro ${doc.id.take(7)} · ${fecha(doc.getLong("fecha"))}", 12, false, gris, item)
                val estado = doc.getString("estado") ?: "Reportado"; texto(estado, 14, true, if (estado == "Resuelto") verde else negro, item)
                val p = LinearLayout.LayoutParams(-1, -2); p.bottomMargin = dp(10); lista.addView(item, p)
            }
        }
    }
    private fun fecha(value: Long?) = if (value == null || value == 0L) "Pendiente" else SimpleDateFormat("dd MMM yyyy HH:mm", Locale("es", "MX")).format(Date(value))
    private fun seguimiento(id: String, desdeAdmin: Boolean = false) {
        volverAdmin = desdeAdmin
        pantalla("Seguimiento", false); titulo("Seguimiento", "Reporte ${id.take(7)}")
        val detalle = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; body.addView(detalle)
        boton(if (desdeAdmin) "Volver al panel" else "Volver a mis reportes") { if (desdeAdmin) panelAdmin() else reportes() }
        listener = db!!.collection("reportes").document(id).addSnapshotListener { doc, e ->
            if (e != null) { error(e); return@addSnapshotListener }; if (doc == null || !doc.exists()) return@addSnapshotListener
            detalle.removeAllViews(); val r = doc.toObject(Reporte::class.java) ?: return@addSnapshotListener
            texto(r.ubicacion, 20, true, parent = detalle); texto(r.descripcion, parent = detalle)
            if (desdeAdmin) texto("GPS: ${r.latitud}, ${r.longitud}", 13, false, gris, detalle)
            try { val bytes = Base64.decode(r.foto, Base64.DEFAULT); val image = ImageView(this).apply { setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)); scaleType = ImageView.ScaleType.FIT_CENTER }; detalle.addView(image, LinearLayout.LayoutParams(-1, dp(150))) } catch (_: Exception) { }
            texto("Estado actual: ${r.estado}", 20, true, parent = detalle); texto("Actualizado: ${fecha(r.actualizado)}", parent = detalle); espacio(detalle)
            texto("Historial del reporte", 18, true, parent = detalle)
            val actual = estados.indexOf(r.estado)
            estados.forEachIndexed { index, estado -> texto("●  ${if (index == 0) "Reporte recibido" else estado} — ${fecha(r.historial[estado])}", 14, true, if (index <= actual) verde else gris, detalle) }
            if (r.uid == auth?.currentUser?.uid) boton("Editar descripción", detalle, Color.WHITE) {
                val edit = EditText(this).apply { setText(r.descripcion) }
                AlertDialog.Builder(this).setTitle("Modificar reporte").setView(edit).setNegativeButton("Cancelar", null).setPositiveButton("Guardar") { _, _ -> if (edit.text.isNotBlank()) doc.reference.update(mapOf("descripcion" to edit.text.toString().trim(), "actualizado" to System.currentTimeMillis())).addOnFailureListener { error(it) } }.show()
            }
            db!!.collection("admins").document(auth!!.currentUser!!.uid).get().addOnSuccessListener { admin ->
                if (admin.exists() && screen == "Seguimiento" && detalle.parent === body && actual in 0..2) boton("Avanzar a ${estados[actual+1]}", detalle) {
                    val next = estados[actual+1]; val now = System.currentTimeMillis(); doc.reference.update(mapOf("estado" to next, "actualizado" to now, "historial.$next" to now)).addOnFailureListener { error(it) }
                }
            }
        }
    }
    private fun mapa() {
        pantalla("Mapa"); titulo("Mapa de baches", "Ubica los reportes de Guadalajara.")
        val m = MapView(this); map = m; m.setTileSource(TileSourceFactory.MAPNIK); m.setMultiTouchControls(true); m.controller.setZoom(13.0); m.controller.setCenter(GeoPoint(20.6736, -103.344)); m.onResume()
        body.addView(m, LinearLayout.LayoutParams(-1, dp(340)))
        texto("© OpenStreetMap contributors", 11, false, gris); texto("Reportes en el mapa", 18, true); val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; body.addView(lista)
        listener = db!!.collection("reportes").addSnapshotListener { snap, e ->
            if (e != null) { error(e); return@addSnapshotListener }; m.overlays.clear(); lista.removeAllViews()
            val docs = snap?.documents.orEmpty(); if (docs.isEmpty()) texto("Todavía no hay reportes.", parent = lista)
            docs.forEach { doc ->
                val r = doc.toObject(Reporte::class.java) ?: return@forEach
                val marker = Marker(m); marker.position = GeoPoint(r.latitud, r.longitud); marker.title = r.ubicacion; marker.snippet = r.estado
                val image = Bitmap.createBitmap(dp(30), dp(36), Bitmap.Config.ARGB_8888); val canvas = Canvas(image); val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = amarillo }; canvas.drawCircle(dp(15).toFloat(), dp(15).toFloat(), dp(13).toFloat(), paint); paint.color = negro; paint.textSize = dp(19).toFloat(); paint.textAlign = Paint.Align.CENTER; canvas.drawText("!", dp(15).toFloat(), dp(22).toFloat(), paint)
                marker.icon = android.graphics.drawable.BitmapDrawable(resources, image); marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                marker.setOnMarkerClickListener { _, _ -> seguimiento(doc.id); true }; m.overlays.add(marker)
                boton("${r.ubicacion} · ${r.estado}", lista, Color.WHITE) { seguimiento(doc.id) }
            }; m.invalidate()
        }
    }
    private var volverAdmin = false
    private fun panelAdmin(filtro: String = "Todos") {
        pantalla("Admin", false)
        titulo("Panel de administrador", "Revisa y atiende los reportes de los ciudadanos.")
        boton("Volver al perfil", color = Color.WHITE) { perfil() }
        val uid = auth?.currentUser?.uid ?: return
        val contenedor = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(contenedor)
        db!!.collection("admins").document(uid).get(Source.SERVER).addOnSuccessListener { admin ->
            if (screen != "Admin" || body !== contenedor.parent || auth?.currentUser?.uid != uid) return@addOnSuccessListener
            if (!admin.exists()) { aviso("No tienes permisos de administrador"); perfil(); return@addOnSuccessListener }
            val resumen = TextView(this).apply { textSize = 16f; setTextColor(negro); setPadding(dp(12), dp(12), dp(12), dp(12)); background = fondo(claro) }
            contenedor.addView(resumen, LinearLayout.LayoutParams(-1, -2))
            espacio(contenedor)
            texto("Filtrar por estado", 14, true, parent = contenedor)
            val opciones = listOf("Todos") + estados
            val selector = Spinner(this)
            selector.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, opciones)
            selector.setSelection(opciones.indexOf(filtro).coerceAtLeast(0))
            contenedor.addView(selector, LinearLayout.LayoutParams(-1, dp(48)))
            espacio(contenedor)
            val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            contenedor.addView(lista)
            var documentos = emptyList<DocumentSnapshot>()
            fun mostrar() {
                lista.removeAllViews()
                val elegido = selector.selectedItem?.toString() ?: "Todos"
                val visibles = documentos.filter { elegido == "Todos" || it.getString("estado") == elegido }
                if (visibles.isEmpty()) texto("No hay reportes para mostrar.", parent = lista)
                visibles.forEach { doc ->
                    val tarjeta = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = fondo(Color.WHITE); setPadding(dp(14), dp(12), dp(14), dp(12)) }
                    texto(doc.getString("ubicacion") ?: "Bache", 18, true, parent = tarjeta)
                    texto("Registro ${doc.id.take(7)} · ${fecha(doc.getLong("fecha"))}", 12, false, gris, tarjeta)
                    val estado = doc.getString("estado") ?: "Reportado"
                    texto(estado, 14, true, if (estado == "Resuelto") verde else negro, tarjeta)
                    boton("Revisar reporte", tarjeta) { seguimiento(doc.id, true) }
                    lista.addView(tarjeta, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
                }
            }
            selector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { mostrar() }
                override fun onNothingSelected(parent: AdapterView<*>?) { }
            }
            listener = db!!.collection("reportes").addSnapshotListener { snap, e ->
                if (e != null) { error(e); return@addSnapshotListener }
                if (screen != "Admin" || body !== contenedor.parent) return@addSnapshotListener
                documentos = snap?.documents.orEmpty().sortedByDescending { it.getLong("fecha") ?: 0L }
                resumen.text = estados.joinToString("\n") { estado -> "$estado: ${documentos.count { it.getString("estado") == estado }}" }
                mostrar()
            }
        }.addOnFailureListener { error(it) }
    }
    private fun perfil() {
        pantalla("Perfil"); titulo("Mi perfil", "Administra los datos de tu cuenta.")
        val user = auth!!.currentUser!!; val card = tarjeta()
        val avatar = TextView(this).apply {
            text = (user.displayName ?: user.email ?: "U").take(1).uppercase(Locale.getDefault())
            textSize = 30f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            setTextColor(negro); background = fondo(amarillo, 50)
        }
        card.addView(avatar, LinearLayout.LayoutParams(dp(76), dp(76)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        espacio(card, 12)
        val nombre = texto(user.displayName ?: "Usuario ciudadano", 20, true, parent = card)
        nombre.gravity = Gravity.CENTER
        texto(user.email ?: "", 13, false, gris, card).gravity = Gravity.CENTER
        val rol = texto("Consultando perfil…", 14, true, gris, card)
        rol.gravity = Gravity.CENTER
        val acceso = boton("Administrar reportes", card) { panelAdmin() }
        acceso.visibility = View.GONE
        db!!.collection("admins").document(user.uid).get(Source.SERVER).addOnSuccessListener { admin ->
            if (screen == "Perfil" && card.parent === body && auth?.currentUser?.uid == user.uid) {
                rol.text = if (admin.exists()) "Administrador" else "Ciudadano"
                rol.setTextColor(if (admin.exists()) verde else gris)
                acceso.visibility = if (admin.exists()) View.VISIBLE else View.GONE
            }
        }.addOnFailureListener { rol.text = "No se pudo verificar el perfil" }
        boton("Datos personales", color = Color.WHITE) {
            val edit = EditText(this).apply { setText(user.displayName ?: "") }
            AlertDialog.Builder(this).setTitle("Cambiar nombre").setView(edit).setNegativeButton("Cancelar", null).setPositiveButton("Guardar") { _, _ ->
                if (edit.text.isNotBlank()) user.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(edit.text.toString().trim()).build()).addOnSuccessListener { nombre.text = user.displayName; db!!.collection("usuarios").document(user.uid).set(mapOf("nombre" to user.displayName)) }.addOnFailureListener { error(it) }
            }.show()
        }
        val toggle = Switch(this).apply { text = "Notificaciones y sonido"; isChecked = prefs.getBoolean("avisos", true); setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("avisos", checked).apply(); if (checked && Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) } }; body.addView(toggle); espacio()
        boton("Ayuda y soporte", color = Color.WHITE) { AlertDialog.Builder(this).setTitle("Ayuda").setMessage("Crea un reporte con ubicación, fotografía y descripción. Consulta su estado en Mis reportes. BacheaGDL es un proyecto escolar, no un servicio oficial del municipio.").setPositiveButton("Aceptar", null).show() }
        boton("Cerrar sesión") { statusListener?.remove(); statusListener = null; auth!!.signOut(); lifecycleScope.launch { try { CredentialManager.create(this@MainActivity).clearCredentialState(ClearCredentialStateRequest()) } catch (_: Exception) { }; login() } }
    }
    private fun observarEstados() {
        statusListener?.remove()
        val uid = auth!!.currentUser!!.uid
        statusListener = misReportes().addSnapshotListener { snap, _ ->
            if (snap == null || snap.metadata.isFromCache) return@addSnapshotListener
            snap.documents.forEach { doc -> val estado = doc.getString("estado") ?: return@forEach; val key = "$uid-${doc.id}"; val anterior = prefs.getString(key, null); if (anterior != null && anterior != estado) notificar("Reporte actualizado", "${doc.getString("ubicacion")}: $estado"); prefs.edit().putString(key, estado).apply() }
        }
    }
    private fun notificar(title: String, message: String) {
        if (!prefs.getBoolean("avisos", true)) return
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel("reportes", "Reportes", NotificationManager.IMPORTANCE_DEFAULT))
        val intent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "reportes") else Notification.Builder(this)
        manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), builder.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(message).setContentIntent(intent).setAutoCancel(true).build())
    }
    override fun onResume() { super.onResume(); map?.onResume() }
    override fun onPause() { map?.onPause(); super.onPause() }
    override fun onDestroy() { listener?.remove(); statusListener?.remove(); map?.onDetach(); super.onDestroy() }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { when (screen) { "Nuevo", "Mapa", "Reportes", "Perfil" -> inicio(); "Admin" -> perfil(); "Seguimiento" -> if (volverAdmin) panelAdmin() else reportes(); "Login" -> bienvenida(); else -> super.onBackPressed() } }
}
