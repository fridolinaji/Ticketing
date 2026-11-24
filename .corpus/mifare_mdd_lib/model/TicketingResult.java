package id.mdd.mifare_mdd_lib.model;

import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000,\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0000\n\u0002\u0010\b\n\u0000\n\u0002\u0010\u000e\n\u0000\n\u0002\u0018\u0002\n\u0002\b\u0017\n\u0002\u0010\u000b\n\u0002\b\u0004\b\u0086\b\u0018\u00002\u00020\u0001B-\u0012\b\b\u0002\u0010\u0002\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0004\u001a\u00020\u0005\u0012\b\b\u0002\u0010\u0006\u001a\u00020\u0007\u0012\b\b\u0002\u0010\b\u001a\u00020\t¢\u0006\u0002\u0010\nJ\t\u0010\u001b\u001a\u00020\u0003HÆ\u0003J\t\u0010\u001c\u001a\u00020\u0005HÆ\u0003J\t\u0010\u001d\u001a\u00020\u0007HÆ\u0003J\t\u0010\u001e\u001a\u00020\tHÆ\u0003J1\u0010\u001f\u001a\u00020\u00002\b\b\u0002\u0010\u0002\u001a\u00020\u00032\b\b\u0002\u0010\u0004\u001a\u00020\u00052\b\b\u0002\u0010\u0006\u001a\u00020\u00072\b\b\u0002\u0010\b\u001a\u00020\tHÆ\u0001J\u0013\u0010 \u001a\u00020!2\b\u0010\"\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010#\u001a\u00020\u0005HÖ\u0001J\t\u0010$\u001a\u00020\u0007HÖ\u0001R\u001a\u0010\u0002\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000b\u0010\f\"\u0004\b\r\u0010\u000eR\u001a\u0010\u0006\u001a\u00020\u0007X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000f\u0010\u0010\"\u0004\b\u0011\u0010\u0012R\u001a\u0010\u0004\u001a\u00020\u0005X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0013\u0010\u0014\"\u0004\b\u0015\u0010\u0016R\u001a\u0010\b\u001a\u00020\tX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0017\u0010\u0018\"\u0004\b\u0019\u0010\u001a¨\u0006%"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/TicketingResult;", "", "code", "Lid/mdd/mifare_mdd_lib/model/TicketingCode;", "readerCode", "", "message", "", "ticket", "Lid/mdd/mifare_mdd_lib/model/Ticket;", "(Lid/mdd/mifare_mdd_lib/model/TicketingCode;ILjava/lang/String;Lid/mdd/mifare_mdd_lib/model/Ticket;)V", "getCode", "()Lid/mdd/mifare_mdd_lib/model/TicketingCode;", "setCode", "(Lid/mdd/mifare_mdd_lib/model/TicketingCode;)V", "getMessage", "()Ljava/lang/String;", "setMessage", "(Ljava/lang/String;)V", "getReaderCode", "()I", "setReaderCode", "(I)V", "getTicket", "()Lid/mdd/mifare_mdd_lib/model/Ticket;", "setTicket", "(Lid/mdd/mifare_mdd_lib/model/Ticket;)V", "component1", "component2", "component3", "component4", "copy", "equals", "", "other", "hashCode", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class TicketingResult {
    private TicketingCode code;
    private String message;
    private int readerCode;
    private Ticket ticket;

    public TicketingResult() {
        this(null, 0, null, null, 15, null);
    }

    public static TicketingResult copy$default(TicketingResult ticketingResult, TicketingCode ticketingCode, int i, String str, Ticket ticket, int i2, Object obj) {
        if ((i2 & 1) != 0) {
            ticketingCode = ticketingResult.code;
        }
        if ((i2 & 2) != 0) {
            i = ticketingResult.readerCode;
        }
        if ((i2 & 4) != 0) {
            str = ticketingResult.message;
        }
        if ((i2 & 8) != 0) {
            ticket = ticketingResult.ticket;
        }
        return ticketingResult.copy(ticketingCode, i, str, ticket);
    }

    public final TicketingCode getCode() {
        return this.code;
    }

    public final int getReaderCode() {
        return this.readerCode;
    }

    public final String getMessage() {
        return this.message;
    }

    public final Ticket getTicket() {
        return this.ticket;
    }

    public final TicketingResult copy(TicketingCode code, int readerCode, String message, Ticket ticket) {
        Intrinsics.checkNotNullParameter(code, "code");
        Intrinsics.checkNotNullParameter(message, "message");
        Intrinsics.checkNotNullParameter(ticket, "ticket");
        return new TicketingResult(code, readerCode, message, ticket);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TicketingResult)) {
            return false;
        }
        TicketingResult ticketingResult = (TicketingResult) other;
        return this.code == ticketingResult.code && this.readerCode == ticketingResult.readerCode && Intrinsics.areEqual(this.message, ticketingResult.message) && Intrinsics.areEqual(this.ticket, ticketingResult.ticket);
    }

    public int hashCode() {
        return (((((this.code.hashCode() * 31) + Integer.hashCode(this.readerCode)) * 31) + this.message.hashCode()) * 31) + this.ticket.hashCode();
    }

    public String toString() {
        return "TicketingResult(code=" + this.code + ", readerCode=" + this.readerCode + ", message=" + this.message + ", ticket=" + this.ticket + ')';
    }

    public TicketingResult(TicketingCode ticketingCode, int i, String str, Ticket ticket) {
        Intrinsics.checkNotNullParameter(ticketingCode, "code");
        Intrinsics.checkNotNullParameter(str, "message");
        Intrinsics.checkNotNullParameter(ticket, "ticket");
        this.code = ticketingCode;
        this.readerCode = i;
        this.message = str;
        this.ticket = ticket;
    }

    public TicketingResult(TicketingCode ticketingCode, int i, String str, Ticket ticket, int i2, DefaultConstructorMarker defaultConstructorMarker) {
        this((i2 & 1) != 0 ? TicketingCode.ERROR_UNKNOWN : ticketingCode, (i2 & 2) != 0 ? 65535 : i, (i2 & 4) != 0 ? "Something Went Wrong" : str, (i2 & 8) != 0 ? Ticket.INSTANCE.getEmptyTicket() : ticket);
    }

    public final TicketingCode getCode() {
        return this.code;
    }

    public final void setCode(TicketingCode ticketingCode) {
        Intrinsics.checkNotNullParameter(ticketingCode, "<set-?>");
        this.code = ticketingCode;
    }

    public final int getReaderCode() {
        return this.readerCode;
    }

    public final void setReaderCode(int i) {
        this.readerCode = i;
    }

    public final String getMessage() {
        return this.message;
    }

    public final void setMessage(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.message = str;
    }

    public final Ticket getTicket() {
        return this.ticket;
    }

    public final void setTicket(Ticket ticket) {
        Intrinsics.checkNotNullParameter(ticket, "<set-?>");
        this.ticket = ticket;
    }
}
