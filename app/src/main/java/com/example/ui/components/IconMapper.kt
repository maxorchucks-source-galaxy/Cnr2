package com.example.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.LocalMall
import androidx.compose.material.icons.filled.LocalPharmacy
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Work
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Fase 4 (Sección 6.3.1 — V-04): Criterio documentado para `contentDescription` en iconos:
 * 1. Iconos con significado semántico propio o que son el único indicador de acción/estado
 *    (por ejemplo: botones de barra superior "Abrir menú", dirección de movimiento "Ingreso" /
 *    "Gasto" / "Transferencia" / "Abono TDC", alertas de estado "Vencido" / "Superado", botones
 *    de editar/eliminar) DEBEN tener un `contentDescription` descriptivo no nulo.
 * 2. Iconos puramente decorativos que acompañan a un `Text` adyacente dentro del mismo nodo
 *    semántico (por ejemplo, el icono junto a la etiqueta de un botón que ya dice "Guardar")
 *    deben usar `contentDescription = null` para evitar que TalkBack lea dos veces la misma etiqueta.
 */
object IconMapper {

  val AVAILABLE_ICONS = listOf(
    "Utensils" to "Comida",
    "Grocery" to "Supermercado",
    "Coffee" to "Café / Snacks",
    "Car" to "Auto / Transporte",
    "GasStation" to "Gasolina",
    "Flight" to "Viajes / Vuelos",
    "Home" to "Hogar / Renta",
    "Zap" to "Luz / Electricidad",
    "Water" to "Agua",
    "Wifi" to "Internet / WiFi",
    "Phone" to "Teléfono / Plan",
    "GasFlame" to "Gas",
    "HeartPulse" to "Salud / Médico",
    "Pharmacy" to "Farmacia",
    "Pets" to "Mascotas",
    "Gym" to "Gimnasio / Deporte",
    "GraduationCap" to "Educación",
    "Tv" to "Streaming / TV",
    "Music" to "Música / Eventos",
    "Gamepad2" to "Juegos / Ocio",
    "ShoppingBag" to "Compras",
    "Clothes" to "Ropa / Calzado",
    "Beauty" to "Belleza / Cuidado",
    "Build" to "Reparación / Taller",
    "Family" to "Familia / Hijos",
    "CreditCard" to "Tarjeta / MSI",
    "Building2" to "Departamental",
    "Briefcase" to "Trabajo / Sueldo",
    "Store" to "Negocio / Ventas",
    "CircleDollarSign" to "Dinero / Efectivo",
    "TrendingUp" to "Inversión",
    "Savings" to "Ahorro / Meta",
    "Taxes" to "Impuestos / Recibo",
    "Gift" to "Regalo / Bono",
    "Security" to "Seguro / Protección",
    "AlertTriangle" to "Urgente / Imprevisto",
    "Tag" to "General"
  )

  fun getIcon(name: String?): ImageVector = when (name) {
    "Utensils" -> Icons.Default.Restaurant
    "Grocery" -> Icons.Default.LocalGroceryStore
    "Coffee" -> Icons.Default.LocalCafe
    "Car" -> Icons.Default.DirectionsCar
    "GasStation" -> Icons.Default.LocalGasStation
    "Flight" -> Icons.Default.Flight
    "Home" -> Icons.Default.Home
    "Zap" -> Icons.Default.ElectricBolt
    "Water" -> Icons.Default.WaterDrop
    "Wifi" -> Icons.Default.Wifi
    "Phone" -> Icons.Default.PhoneAndroid
    "GasFlame" -> Icons.Default.LocalFireDepartment
    "HeartPulse" -> Icons.Default.Favorite
    "Pharmacy" -> Icons.Default.LocalPharmacy
    "Pets" -> Icons.Default.Pets
    "Gym" -> Icons.Default.FitnessCenter
    "GraduationCap" -> Icons.Default.School
    "Tv" -> Icons.Default.Tv
    "Music" -> Icons.Default.MusicNote
    "Gamepad2" -> Icons.Default.SportsEsports
    "ShoppingBag" -> Icons.Default.LocalMall
    "Clothes" -> Icons.Default.Checkroom
    "Beauty" -> Icons.Default.Face
    "Build" -> Icons.Default.Build
    "Family" -> Icons.Default.ChildCare
    "CreditCard" -> Icons.Default.CreditCard
    "Building2" -> Icons.Default.AccountBalance
    "Briefcase" -> Icons.Default.Work
    "Store" -> Icons.Default.Storefront
    "CircleDollarSign" -> Icons.Default.AttachMoney
    "TrendingUp" -> Icons.Default.TrendingUp
    "Savings" -> Icons.Default.Savings
    "Taxes" -> Icons.Default.ReceiptLong
    "Gift" -> Icons.Default.CardGiftcard
    "Security" -> Icons.Default.Security
    "AlertTriangle" -> Icons.Default.Warning
    else -> Icons.Default.Label
  }

  fun getCategoryDefaultIcon(categoryName: String): ImageVector = when (categoryName) {
    "Alimentación" -> Icons.Default.Restaurant
    "Supermercado", "Despensa" -> Icons.Default.LocalGroceryStore
    "Transporte" -> Icons.Default.DirectionsCar
    "Gasolina" -> Icons.Default.LocalGasStation
    "Vivienda" -> Icons.Default.Home
    "Servicios" -> Icons.Default.ElectricBolt
    "Internet", "WiFi" -> Icons.Default.Wifi
    "Salud" -> Icons.Default.Favorite
    "Farmacia" -> Icons.Default.LocalPharmacy
    "Mascotas" -> Icons.Default.Pets
    "Educación" -> Icons.Default.School
    "Suscripciones" -> Icons.Default.Tv
    "Entretenimiento" -> Icons.Default.SportsEsports
    "Compras" -> Icons.Default.LocalMall
    "Ropa" -> Icons.Default.Checkroom
    "Deudas / MSI" -> Icons.Default.CreditCard
    "Crédito departamental" -> Icons.Default.AccountBalance
    "Sueldo", "Honorarios / Freelance" -> Icons.Default.Work
    "Ventas / Negocio" -> Icons.Default.Storefront
    "Rendimientos" -> Icons.Default.TrendingUp
    "Ahorro" -> Icons.Default.Savings
    else -> Icons.Default.Label
  }

  fun movementTypeContentDescription(type: String): String = when (type.uppercase()) {
    "INCOME" -> "Ingreso"
    "EXPENSE" -> "Gasto"
    "TRANSFER" -> "Transferencia"
    "CREDIT_PAYMENT" -> "Abono a deuda o tarjeta"
    "SAVING" -> "Aporte a meta de ahorro"
    "ADJUST" -> "Ajuste de saldo"
    else -> "Movimiento"
  }

  fun categoryContentDescription(categoryName: String): String =
    "Categoría ${categoryName.ifBlank { "General" }}"
}
