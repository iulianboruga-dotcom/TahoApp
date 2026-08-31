package ro.upt.tahoapp.domain.model

/**
 * Cele patru stari inregistrate de un tahograf digital.
 *
 * Distinctia dintre ele nu este cosmetica: [WORK] si [AVAILABILITY] opresc
 * acumularea timpului de condus, dar NU reseteaza contorul de condus continuu.
 * Doar [REST] il reseteaza, si numai daca dureaza suficient.
 */
enum class DriverStatus {
    /** Vehiculul se deplaseaza. */
    DRIVING,

    /** Alta munca: incarcare, descarcare, formalitati. */
    WORK,

    /** Disponibilitate: asteptare, timp petrecut ca al doilea sofer. */
    AVAILABILITY,

    /** Pauza sau repaus. Singura stare care poate reseta condusul continuu. */
    REST;

    /** Contribuie la timpul de conducere? */
    val isDriving: Boolean get() = this == DRIVING

    /**
     * Poate constitui pauza in sensul art. 7?
     * Doar repausul; o oprire in care soferul descarca marfa este munca.
     */
    val isBreak: Boolean get() = this == REST
}
