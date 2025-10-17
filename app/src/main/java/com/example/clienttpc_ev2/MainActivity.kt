package com.example.clienttpc_ev2

import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Socket

class MainActivity : AppCompatActivity() {

    // Views principales
    private lateinit var tvCounter: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnIncrement: Button
    private lateinit var btnConnect: Button
    private lateinit var btnDisconnect: Button
    private lateinit var etServerIP: EditText
    private lateinit var etServerPort: EditText

    // Variables del cliente
    private var productCount = 0
    private var clientSocket: Socket? = null
    private var out: PrintWriter? = null
    private var input: BufferedReader? = null
    private var isConnected = false
    private var listeningJob: Job? = null

    // Corrutinas
    private val scope = MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        initializeViews()
        setupClickListeners()
    }

    private fun initializeViews() {
        tvCounter = findViewById(R.id.tvCounter)
        tvStatus = findViewById(R.id.tvStatus)
        btnIncrement = findViewById(R.id.btnIncrement)
        btnConnect = findViewById(R.id.btnConnect)
        btnDisconnect = findViewById(R.id.btnDisconnect)
        etServerIP = findViewById(R.id.etServerIP)
        etServerPort = findViewById(R.id.etServerPort)

        updateCounterDisplay()
        btnIncrement.isEnabled = false
        btnDisconnect.visibility = View.GONE

        // Valores por defecto
        etServerIP.setText("10.0.2.2") // IP para emulador
        etServerPort.setText("8080")
    }

    private fun setupClickListeners() {
        btnIncrement.setOnClickListener {
            productCount++
            updateCounterDisplay()
            sendCountToServer()
        }

        btnConnect.setOnClickListener {
            connectToServer()
        }

        btnDisconnect.setOnClickListener {
            disconnectFromServer()
        }
    }

    private fun updateCounterDisplay() {
        tvCounter.text = productCount.toString()
    }

    private fun connectToServer() {
        val serverIP = etServerIP.text.toString().trim() // ← Obtener del EditText
        val serverPort = etServerPort.text.toString().toIntOrNull() ?: 8080 // ← Obtener del EditText

        scope.launch {
            try {
                btnConnect.isEnabled = false
                tvStatus.text = "Conectando..."

                withContext(Dispatchers.IO) {
                    clientSocket = Socket(serverIP, serverPort)
                    out = PrintWriter(clientSocket!!.getOutputStream(), true)

                    // ENVIAR CABECERA DE IDENTIFICACIÓN (esto va en el CLIENTE)
                    out?.println("CLIENTE-PRODUCTOS")

                    input = BufferedReader(InputStreamReader(clientSocket!!.getInputStream()))
                    isConnected = true
                }

                runOnUiThread {
                    tvStatus.text = "Conectado al servidor ✅"
                    btnIncrement.isEnabled = true
                    btnConnect.visibility = View.GONE
                    btnDisconnect.visibility = View.VISIBLE
                    etServerIP.isEnabled = false
                    etServerPort.isEnabled = false
                    Toast.makeText(this@MainActivity, "Conectado al servidor", Toast.LENGTH_SHORT).show()
                }

                startListeningForReset()

            } catch (e: Exception) {
                e.printStackTrace()
                runOnUiThread {
                    tvStatus.text = "Error de conexión ❌"
                    btnIncrement.isEnabled = false
                    btnConnect.isEnabled = true
                    Toast.makeText(
                        this@MainActivity,
                        "Error: ${e.message ?: "No se pudo conectar"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun disconnectFromServer() {
        isConnected = false
        listeningJob?.cancel()

        try {
            out?.close()
            input?.close()
            clientSocket?.close()
        } catch (e: Exception) {
            e.printStackTrace()
        }

        runOnUiThread {
            tvStatus.text = "Desconectado"
            btnIncrement.isEnabled = false
            btnConnect.visibility = View.VISIBLE
            btnDisconnect.visibility = View.GONE
            btnConnect.isEnabled = true
            etServerIP.isEnabled = true
            etServerPort.isEnabled = true
            Toast.makeText(this, "Desconectado del servidor", Toast.LENGTH_SHORT).show()
        }
    }

    private fun sendCountToServer() {
        if (isConnected && out != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    out?.println("COUNT:$productCount")
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        tvStatus.text = "Error enviando datos"
                        disconnectFromServer()
                    }
                }
            }
        }
    }

    private fun startListeningForReset() {
        listeningJob = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    while (isConnected) {
                        val message = input?.readLine()
                        if (message == "RESET") {
                            withContext(Dispatchers.Main) {
                                productCount = 0
                                updateCounterDisplay()
                                Toast.makeText(this@MainActivity, "Contador reiniciado por servidor", Toast.LENGTH_SHORT).show()
                            }
                        } else if (message == null) {
                            // Conexión cerrada por el servidor
                            withContext(Dispatchers.Main) {
                                disconnectFromServer()
                            }
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                if (isConnected) {
                    withContext(Dispatchers.Main) {
                        disconnectFromServer()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        listeningJob?.cancel()
        scope.cancel()
        disconnectFromServer()
    }
}