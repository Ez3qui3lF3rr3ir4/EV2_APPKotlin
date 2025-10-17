package com.example.servertpc_ev2

import androidx.appcompat.app.AppCompatActivity
import android.os.Bundle
import android.graphics.Color
import android.widget.*
import android.view.View
import kotlinx.coroutines.*
import java.io.BufferedReader
import android.net.wifi.WifiManager
import android.text.format.Formatter
import android.content.Context.WIFI_SERVICE
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ConcurrentLinkedQueue
import java.net.NetworkInterface
import java.net.Inet4Address


// Data class para el registro histórico
data class CountRecord(
    val timestamp: String,
    val count: Int,
    val type: String // "INCREMENT" o "RESET"
)

class MainActivity : AppCompatActivity() {

    // Views principales
    private lateinit var tvCounter: TextView
    private lateinit var tvMaxCount: TextView
    private lateinit var tvAlert: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnReset: Button
    private lateinit var btnStartServer: Button
    private lateinit var btnStopServer: Button
    private lateinit var etServerPort: EditText
    private lateinit var tvHistory: TextView

    // Variables del servidor
    private var currentCount = 0
    private var maxCount = 0
    private val countLimit = 10
    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var out: PrintWriter? = null
    private var serverRunning = false

    // Historial y estadísticas
    private val historyRecords = ConcurrentLinkedQueue<CountRecord>()

    // Corrutinas
    private val scope = MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        initializeViews()
        setupClickListeners()
        addHistoryRecord("INITIAL")
    }

    private fun initializeViews() {
        tvCounter = findViewById(R.id.tvCounter)
        tvMaxCount = findViewById(R.id.tvMaxCount)
        tvAlert = findViewById(R.id.tvAlert)
        tvStatus = findViewById(R.id.tvStatus)
        btnReset = findViewById(R.id.btnReset)
        btnStartServer = findViewById(R.id.btnStartServer)
        btnStopServer = findViewById(R.id.btnStopServer)
        etServerPort = findViewById(R.id.etServerPort)
        tvHistory = findViewById(R.id.tvHistory)

        updateDisplay()
        btnReset.isEnabled = false
    }

    private fun setupClickListeners() {
        btnReset.setOnClickListener {
            sendResetSignal()
            resetCounter()
            addHistoryRecord("RESET")
        }

        btnStartServer.setOnClickListener {
            startServer()
        }

        btnStopServer.setOnClickListener {
            stopServer()
        }
    }

    private fun addHistoryRecord(type: String) {
        val dateFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val timestamp = dateFormat.format(Date())

        val record = when (type) {
            "INCREMENT" -> CountRecord(timestamp, currentCount, "INCREMENT")
            "RESET" -> CountRecord(timestamp, 0, "RESET")
            else -> CountRecord(timestamp, currentCount, "INITIAL")
        }

        historyRecords.add(record)

        // Mantener solo los últimos 15 registros
        if (historyRecords.size > 15) {
            historyRecords.poll()
        }

        updateHistoryDisplay()
    }

    private fun updateHistoryDisplay() {
        val historyText = StringBuilder()
        historyText.append("Historial (${historyRecords.size} eventos):\n\n")

        historyRecords.toList().reversed().forEach { record ->
            val icon = when (record.type) {
                "INCREMENT" -> "📈"
                "RESET" -> "🔄"
                else -> "⚡"
            }
            historyText.append("$icon ${record.timestamp} - Conteo: ${record.count}\n")
        }

        tvHistory.text = historyText.toString()
    }

    private fun startServer() {
        val port = etServerPort.text.toString().toIntOrNull() ?: 8080

        // Mostrar IP inmediatamente
        val ip = getLocalIpAddress()
        tvStatus.text = "IP del servidor: $ip\nPuerto: $port\nIniciando..."

        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    serverSocket = ServerSocket(port)
                    serverRunning = true
                }

                runOnUiThread {
                    tvStatus.text = "✅ Servidor activo\nIP: $ip\nPuerto: $port\nEsperando clientes..."
                    btnStartServer.visibility = View.GONE
                    btnStopServer.visibility = View.VISIBLE
                    etServerPort.isEnabled = false
                    Toast.makeText(this@MainActivity, "Servidor iniciado en $ip:$port", Toast.LENGTH_LONG).show()
                }

                acceptConnections()

            } catch (e: Exception) {
                e.printStackTrace()
                runOnUiThread {
                    tvStatus.text = "❌ Error: ${e.message}\nIP: $ip\nPuerto: $port"
                    Toast.makeText(this@MainActivity, "Error al iniciar servidor", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun stopServer() {
        serverRunning = false
        try {
            out?.close()
            clientSocket?.close()
            serverSocket?.close()
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Resetear variables
        clientSocket = null
        out = null

        runOnUiThread {
            tvStatus.text = "Servidor: Detenido"
            btnStartServer.visibility = View.VISIBLE
            btnStopServer.visibility = View.GONE
            etServerPort.isEnabled = true
            btnReset.isEnabled = false
            Toast.makeText(this@MainActivity, "🛑 Servidor detenido", Toast.LENGTH_SHORT).show()
        }
    }

    private fun acceptConnections() {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    clientSocket = serverSocket!!.accept()
                    val input = BufferedReader(InputStreamReader(clientSocket!!.getInputStream()))

                    // Verificar cabecera de identificación
                    val header = input.readLine()
                    if (header == "CLIENTE-PRODUCTOS") {
                        out = PrintWriter(clientSocket!!.getOutputStream(), true)

                        withContext(Dispatchers.Main) {
                            tvStatus.text = "Servidor: Cliente autorizado conectado ✅"
                            btnReset.isEnabled = true
                            Toast.makeText(this@MainActivity, "📱 Cliente autorizado conectado", Toast.LENGTH_SHORT).show()
                        }

                        startListeningForCount()
                    } else {
                        // Cabecera incorrecta, cerrar conexión
                        clientSocket?.close()
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "❌ Cliente no autorizado rechazado", Toast.LENGTH_SHORT).show()
                        }
                        // Esperar nueva conexión
                        if (serverRunning) {
                            acceptConnections()
                        }
                    }
                }
            } catch (e: Exception) {
                if (serverRunning) {
                    e.printStackTrace()
                    runOnUiThread {
                        tvStatus.text = "Servidor: Error en conexión"
                    }
                    if (serverRunning) {
                        acceptConnections()
                    }
                }
            }
        }
    }

    private fun startListeningForCount() {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val input = BufferedReader(InputStreamReader(clientSocket!!.getInputStream()))
                    while (serverRunning) {
                        val message = input.readLine()
                        if (message != null && message.startsWith("COUNT:")) {
                            val countStr = message.substring(6)
                            val newCount = countStr.toInt()

                            withContext(Dispatchers.Main) {
                                currentCount = newCount
                                updateMaxCount()
                                updateDisplay()
                                checkAlertCondition()
                                addHistoryRecord("INCREMENT")
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (serverRunning) {
                    e.printStackTrace()
                    runOnUiThread {
                        tvStatus.text = "Servidor: Cliente desconectado"
                        btnReset.isEnabled = false
                        Toast.makeText(this@MainActivity, "📱 Cliente desconectado", Toast.LENGTH_SHORT).show()
                    }
                    if (serverRunning) {
                        acceptConnections()
                    }
                }
            }
        }
    }

    private fun updateMaxCount() {
        if (currentCount > maxCount) {
            maxCount = currentCount
        }
    }

    private fun updateDisplay() {
        tvCounter.text = currentCount.toString()
        tvMaxCount.text = "Máximo: $maxCount"
    }

    private fun checkAlertCondition() {
        if (currentCount >= countLimit) {
            tvAlert.text = "🚨 ALERTA: Límite de $countLimit alcanzado!"
            tvAlert.setBackgroundColor(Color.RED)
        } else {
            tvAlert.text = "✅ Estado: Normal"
            tvAlert.setBackgroundColor(Color.GREEN)
        }
    }

    private fun resetCounter() {
        currentCount = 0
        updateDisplay()
        checkAlertCondition()
        Toast.makeText(this, "🔄 Contador reiniciado", Toast.LENGTH_SHORT).show()
    }

    private fun sendResetSignal() {
        if (out != null) {
            scope.launch(Dispatchers.IO) {
                out?.println("RESET")
            }
        }
    }

    private fun getLocalIpAddress(): String {
        return try {
            // Método 1: Usar NetworkInterface (más confiable)
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (intf in interfaces) {
                for (addr in Collections.list(intf.inetAddresses)) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        return addr.hostAddress
                    }
                }
            }

            // Método 2: Fallback con WifiManager
            try {
                val wifiManager = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
                val ip = Formatter.formatIpAddress(wifiManager.connectionInfo.ipAddress)
                if (ip != "0.0.0.0") return ip
            } catch (e: Exception) {
                e.printStackTrace()
            }

            "IP no disponible"
        } catch (e: Exception) {
            e.printStackTrace()
            "Error obteniendo IP"
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        stopServer()
    }
}