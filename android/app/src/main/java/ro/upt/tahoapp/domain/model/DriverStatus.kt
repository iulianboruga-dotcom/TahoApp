package ro.upt.tahoapp.domain.model

/**
 * Cele patru stari inregistrate de un tahograf digital.
 *
 * Distinctia dintre ele nu este cosmetica: [WORK] opreste acumularea timpului
 * de condus, dar NU reseteaza contorul de condus continuu. [REST] si
 * [AVAILABILITY] il reseteaza, ca la tahograf, daca dureaza suficient. Repausul
 * zilnic si saptamanal ramane insa numai [REST].
 */
enum class DriverStatus {
    /** Vehiculul se deplaseaza. */
    DRIVING,

    /** Alta munca: incarcare, descarcare, formalitati. */
    WORK,

    /** Disponibilitate: asteptare, timp petrecut ca al doilea sofer. */
    AVAILABILITY,

    /** Pauza sau repaus. Singura stare care conteaza ca repaus zilnic sau saptamanal. */
    REST;

    /** Contribuie la timpul de conducere? */
    val isDriving: Boolean get() = this == DRIVING

    /**
     * Conteaza ca pauza pentru condusul continuu (art. 7)? Repausul si
     * disponibilitatea, cum le numara tahograful; o oprire in care soferul
     * descarca marfa este munca.
     */
    val isBreak: Boolean get() = this == REST || this == AVAILABILITY
}
