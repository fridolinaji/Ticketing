package id.mdd.mifare_mdd_lib.model;

import com.sunmi.scan.Config;
import id.mdd.mifare_mdd_lib.model.historycard.DataCard;
import java.util.List;
import kotlin.Metadata;
import kotlin.collections.CollectionsKt;
import kotlin.io.ConstantsKt;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;
import kotlinx.coroutines.scheduling.WorkQueueKt;
import org.apache.http.cookie.ClientCookie;

@Metadata(d1 = {"\u0000<\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u000e\n\u0002\b\u0004\n\u0002\u0010\b\n\u0002\b\u0002\n\u0002\u0010 \n\u0002\u0018\u0002\n\u0002\b\u000f\n\u0002\u0010\u000b\n\u0000\n\u0002\u0018\u0002\n\u0002\b\u0005\n\u0002\u0010\t\n\u0002\be\b\u0086\b\u0018\u0000 \u0088\u00012\u00020\u0001:\u0002\u0088\u0001B±\u0002\u0012\b\b\u0002\u0010\u0002\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0004\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0005\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0006\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0007\u001a\u00020\b\u0012\b\b\u0002\u0010\t\u001a\u00020\b\u0012\u000e\b\u0002\u0010\n\u001a\b\u0012\u0004\u0012\u00020\f0\u000b\u0012\b\b\u0002\u0010\r\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u000e\u001a\u00020\b\u0012\b\b\u0002\u0010\u000f\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0010\u001a\u00020\b\u0012\b\b\u0002\u0010\u0011\u001a\u00020\b\u0012\b\b\u0002\u0010\u0012\u001a\u00020\b\u0012\b\b\u0002\u0010\u0013\u001a\u00020\b\u0012\b\b\u0002\u0010\u0014\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0015\u001a\u00020\b\u0012\b\b\u0002\u0010\u0016\u001a\u00020\b\u0012\b\b\u0002\u0010\u0017\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0018\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0019\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u001a\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u001b\u001a\u00020\u001c\u0012\u0010\b\u0002\u0010\u001d\u001a\n\u0012\u0006\u0012\u0004\u0018\u00010\u001e0\u000b\u0012\u000e\b\u0002\u0010\u001f\u001a\b\u0012\u0004\u0012\u00020\f0\u000b\u0012\b\b\u0002\u0010 \u001a\u00020\u0003\u0012\b\b\u0002\u0010!\u001a\u00020\u0003\u0012\b\b\u0002\u0010\"\u001a\u00020\u001c\u0012\b\b\u0002\u0010#\u001a\u00020$¢\u0006\u0002\u0010%J\t\u0010g\u001a\u00020\u0003HÆ\u0003J\t\u0010h\u001a\u00020\u0003HÆ\u0003J\t\u0010i\u001a\u00020\bHÆ\u0003J\t\u0010j\u001a\u00020\bHÆ\u0003J\t\u0010k\u001a\u00020\bHÆ\u0003J\t\u0010l\u001a\u00020\bHÆ\u0003J\t\u0010m\u001a\u00020\u0003HÆ\u0003J\t\u0010n\u001a\u00020\bHÆ\u0003J\t\u0010o\u001a\u00020\bHÆ\u0003J\t\u0010p\u001a\u00020\u0003HÆ\u0003J\t\u0010q\u001a\u00020\u0003HÆ\u0003J\t\u0010r\u001a\u00020\u0003HÆ\u0003J\t\u0010s\u001a\u00020\u0003HÆ\u0003J\t\u0010t\u001a\u00020\u0003HÆ\u0003J\t\u0010u\u001a\u00020\u001cHÆ\u0003J\u0011\u0010v\u001a\n\u0012\u0006\u0012\u0004\u0018\u00010\u001e0\u000bHÆ\u0003J\u000f\u0010w\u001a\b\u0012\u0004\u0012\u00020\f0\u000bHÆ\u0003J\t\u0010x\u001a\u00020\u0003HÆ\u0003J\t\u0010y\u001a\u00020\u0003HÆ\u0003J\t\u0010z\u001a\u00020\u001cHÆ\u0003J\t\u0010{\u001a\u00020$HÆ\u0003J\t\u0010|\u001a\u00020\u0003HÆ\u0003J\t\u0010}\u001a\u00020\u0003HÆ\u0003J\t\u0010~\u001a\u00020\bHÆ\u0003J\t\u0010\u007f\u001a\u00020\bHÆ\u0003J\u0010\u0010\u0080\u0001\u001a\b\u0012\u0004\u0012\u00020\f0\u000bHÆ\u0003J\n\u0010\u0081\u0001\u001a\u00020\u0003HÆ\u0003J\n\u0010\u0082\u0001\u001a\u00020\bHÆ\u0003J¶\u0002\u0010\u0083\u0001\u001a\u00020\u00002\b\b\u0002\u0010\u0002\u001a\u00020\u00032\b\b\u0002\u0010\u0004\u001a\u00020\u00032\b\b\u0002\u0010\u0005\u001a\u00020\u00032\b\b\u0002\u0010\u0006\u001a\u00020\u00032\b\b\u0002\u0010\u0007\u001a\u00020\b2\b\b\u0002\u0010\t\u001a\u00020\b2\u000e\b\u0002\u0010\n\u001a\b\u0012\u0004\u0012\u00020\f0\u000b2\b\b\u0002\u0010\r\u001a\u00020\u00032\b\b\u0002\u0010\u000e\u001a\u00020\b2\b\b\u0002\u0010\u000f\u001a\u00020\u00032\b\b\u0002\u0010\u0010\u001a\u00020\b2\b\b\u0002\u0010\u0011\u001a\u00020\b2\b\b\u0002\u0010\u0012\u001a\u00020\b2\b\b\u0002\u0010\u0013\u001a\u00020\b2\b\b\u0002\u0010\u0014\u001a\u00020\u00032\b\b\u0002\u0010\u0015\u001a\u00020\b2\b\b\u0002\u0010\u0016\u001a\u00020\b2\b\b\u0002\u0010\u0017\u001a\u00020\u00032\b\b\u0002\u0010\u0018\u001a\u00020\u00032\b\b\u0002\u0010\u0019\u001a\u00020\u00032\b\b\u0002\u0010\u001a\u001a\u00020\u00032\b\b\u0002\u0010\u001b\u001a\u00020\u001c2\u0010\b\u0002\u0010\u001d\u001a\n\u0012\u0006\u0012\u0004\u0018\u00010\u001e0\u000b2\u000e\b\u0002\u0010\u001f\u001a\b\u0012\u0004\u0012\u00020\f0\u000b2\b\b\u0002\u0010 \u001a\u00020\u00032\b\b\u0002\u0010!\u001a\u00020\u00032\b\b\u0002\u0010\"\u001a\u00020\u001c2\b\b\u0002\u0010#\u001a\u00020$HÆ\u0001J\u0015\u0010\u0084\u0001\u001a\u00020\u001c2\t\u0010\u0085\u0001\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\n\u0010\u0086\u0001\u001a\u00020\bHÖ\u0001J\n\u0010\u0087\u0001\u001a\u00020\u0003HÖ\u0001R\u001a\u0010#\u001a\u00020$X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b&\u0010'\"\u0004\b(\u0010)R\u001a\u0010\u0012\u001a\u00020\bX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b*\u0010+\"\u0004\b,\u0010-R\u001a\u0010\u0010\u001a\u00020\bX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b.\u0010+\"\u0004\b/\u0010-R\u001a\u0010\u0019\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b0\u00101\"\u0004\b2\u00103R\u001a\u0010\u0018\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b4\u00101\"\u0004\b5\u00103R\u001a\u0010\u0016\u001a\u00020\bX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b6\u0010+\"\u0004\b7\u0010-R\u001a\u0010\u0017\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b8\u00101\"\u0004\b9\u00103R\u001a\u0010\u001a\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b:\u00101\"\u0004\b;\u00103R\u001a\u0010\u0005\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b<\u00101\"\u0004\b=\u00103R\u001a\u0010\u000f\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b>\u00101\"\u0004\b?\u00103R\u001a\u0010\u0015\u001a\u00020\bX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b@\u0010+\"\u0004\bA\u0010-R\u001a\u0010\u0002\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\bB\u00101\"\u0004\bC\u00103R\u001a\u0010\"\u001a\u00020\u001cX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\bD\u0010E\"\u0004\bF\u0010GR\u001a\u0010\u0007\u001a\u00020\bX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\bH\u0010+\"\u0004\bI\u0010-R\"\u0010\u001d\u001a\n\u0012\u0006\u0012\u0004\u0018\u00010\u001e0\u000bX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\bJ\u0010K\"\u0004\bL\u0010MR\u001a\u0010\u001b\u001a\u00020\u001cX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001b\u0010E\"\u0004\bN\u0010GR \u0010\u001f\u001a\b\u0012\u0004\u0012\u00020\f0\u000bX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\bO\u0010K\"\u0004\bP\u0010MR \u0010\n\u001a\b\u0012\u0004\u0012\u00020\f0\u000bX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\bQ\u0010K\"\u0004\bR\u0010MR\u001a\u0010\t\u001a\u00020\bX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\bS\u0010+\"\u0004\bT\u0010-R\u001a\u0010\u0004\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\bU\u00101\"\u0004\bV\u00103R\u001a\u0010\u0013\u001a\u00020\bX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\bW\u0010+\"\u0004\bX\u0010-R\u001a\u0010\r\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\bY\u00101\"\u0004\bZ\u00103R\u001a\u0010\u0014\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b[\u00101\"\u0004\b\\\u00103R\u001a\u0010 \u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b]\u00101\"\u0004\b^\u00103R\u001a\u0010\u0006\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b_\u00101\"\u0004\b`\u00103R\u001a\u0010\u0011\u001a\u00020\bX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\ba\u0010+\"\u0004\bb\u0010-R\u001a\u0010!\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\bc\u00101\"\u0004\bd\u00103R\u001a\u0010\u000e\u001a\u00020\bX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\be\u0010+\"\u0004\bf\u0010-¨\u0006\u0089\u0001"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/Ticket;", "", "cardUid", "", "name", "cardExpirity", "ticketExpirity", "deposit", "", "minBalance", "listGate", "", "Lid/mdd/mifare_mdd_lib/model/Gate;", "regDb", ClientCookie.VERSION_ATTR, "cardNumber", "balance", "topupAmount", "amount", "point", "report", "cardType", "bankType", "bankTypeStr", "bankTid", "bankMid", "benefitMember", "isMember", "", "historyCard", "Lid/mdd/mifare_mdd_lib/model/historycard/DataCard;", "listDataTicketRedeemed", "terminal", "trxReff", "cashOutOnly", "acak", "", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;IILjava/util/List;Ljava/lang/String;ILjava/lang/String;IIIILjava/lang/String;IILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ZLjava/util/List;Ljava/util/List;Ljava/lang/String;Ljava/lang/String;ZJ)V", "getAcak", "()J", "setAcak", "(J)V", "getAmount", "()I", "setAmount", "(I)V", "getBalance", "setBalance", "getBankMid", "()Ljava/lang/String;", "setBankMid", "(Ljava/lang/String;)V", "getBankTid", "setBankTid", "getBankType", "setBankType", "getBankTypeStr", "setBankTypeStr", "getBenefitMember", "setBenefitMember", "getCardExpirity", "setCardExpirity", "getCardNumber", "setCardNumber", "getCardType", "setCardType", "getCardUid", "setCardUid", "getCashOutOnly", "()Z", "setCashOutOnly", "(Z)V", "getDeposit", "setDeposit", "getHistoryCard", "()Ljava/util/List;", "setHistoryCard", "(Ljava/util/List;)V", "setMember", "getListDataTicketRedeemed", "setListDataTicketRedeemed", "getListGate", "setListGate", "getMinBalance", "setMinBalance", "getName", "setName", "getPoint", "setPoint", "getRegDb", "setRegDb", "getReport", "setReport", "getTerminal", "setTerminal", "getTicketExpirity", "setTicketExpirity", "getTopupAmount", "setTopupAmount", "getTrxReff", "setTrxReff", "getVersion", "setVersion", "component1", "component10", "component11", "component12", "component13", "component14", "component15", "component16", "component17", "component18", "component19", "component2", "component20", "component21", "component22", "component23", "component24", "component25", "component26", "component27", "component28", "component3", "component4", "component5", "component6", "component7", "component8", "component9", "copy", "equals", "other", "hashCode", "toString", "Companion", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class Ticket {

    public static final Companion INSTANCE = new Companion(null);
    private long acak;
    private int amount;
    private int balance;
    private String bankMid;
    private String bankTid;
    private int bankType;
    private String bankTypeStr;
    private String benefitMember;
    private String cardExpirity;
    private String cardNumber;
    private int cardType;
    private String cardUid;
    private boolean cashOutOnly;
    private int deposit;
    private List<DataCard> historyCard;
    private boolean isMember;
    private List<Gate> listDataTicketRedeemed;
    private List<Gate> listGate;
    private int minBalance;
    private String name;
    private int point;
    private String regDb;
    private String report;
    private String terminal;
    private String ticketExpirity;
    private int topupAmount;
    private String trxReff;
    private int version;

    public Ticket() {
        this(null, null, null, null, 0, 0, null, null, 0, null, 0, 0, 0, 0, null, 0, 0, null, null, null, null, false, null, null, null, null, false, 0L, 268435455, null);
    }

    public final String getCardUid() {
        return this.cardUid;
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final int getBalance() {
        return this.balance;
    }

    public final int getTopupAmount() {
        return this.topupAmount;
    }

    public final int getAmount() {
        return this.amount;
    }

    public final int getPoint() {
        return this.point;
    }

    public final String getReport() {
        return this.report;
    }

    public final int getCardType() {
        return this.cardType;
    }

    public final int getBankType() {
        return this.bankType;
    }

    public final String getBankTypeStr() {
        return this.bankTypeStr;
    }

    public final String getBankTid() {
        return this.bankTid;
    }

    public final String getName() {
        return this.name;
    }

    public final String getBankMid() {
        return this.bankMid;
    }

    public final String getBenefitMember() {
        return this.benefitMember;
    }

    public final boolean getIsMember() {
        return this.isMember;
    }

    public final List<DataCard> component23() {
        return this.historyCard;
    }

    public final List<Gate> component24() {
        return this.listDataTicketRedeemed;
    }

    public final String getTerminal() {
        return this.terminal;
    }

    public final String getTrxReff() {
        return this.trxReff;
    }

    public final boolean getCashOutOnly() {
        return this.cashOutOnly;
    }

    public final long getAcak() {
        return this.acak;
    }

    public final String getCardExpirity() {
        return this.cardExpirity;
    }

    public final String getTicketExpirity() {
        return this.ticketExpirity;
    }

    public final int getDeposit() {
        return this.deposit;
    }

    public final int getMinBalance() {
        return this.minBalance;
    }

    public final List<Gate> component7() {
        return this.listGate;
    }

    public final String getRegDb() {
        return this.regDb;
    }

    public final int getVersion() {
        return this.version;
    }

    public final Ticket copy(String cardUid, String name, String cardExpirity, String ticketExpirity, int deposit, int minBalance, List<Gate> listGate, String regDb, int version, String cardNumber, int balance, int topupAmount, int amount, int point, String report, int cardType, int bankType, String bankTypeStr, String bankTid, String bankMid, String benefitMember, boolean isMember, List<DataCard> historyCard, List<Gate> listDataTicketRedeemed, String terminal, String trxReff, boolean cashOutOnly, long acak) {
        Intrinsics.checkNotNullParameter(cardUid, "cardUid");
        Intrinsics.checkNotNullParameter(name, "name");
        Intrinsics.checkNotNullParameter(cardExpirity, "cardExpirity");
        Intrinsics.checkNotNullParameter(ticketExpirity, "ticketExpirity");
        Intrinsics.checkNotNullParameter(listGate, "listGate");
        Intrinsics.checkNotNullParameter(regDb, "regDb");
        Intrinsics.checkNotNullParameter(cardNumber, "cardNumber");
        Intrinsics.checkNotNullParameter(report, "report");
        Intrinsics.checkNotNullParameter(bankTypeStr, "bankTypeStr");
        Intrinsics.checkNotNullParameter(bankTid, "bankTid");
        Intrinsics.checkNotNullParameter(bankMid, "bankMid");
        Intrinsics.checkNotNullParameter(benefitMember, "benefitMember");
        Intrinsics.checkNotNullParameter(historyCard, "historyCard");
        Intrinsics.checkNotNullParameter(listDataTicketRedeemed, "listDataTicketRedeemed");
        Intrinsics.checkNotNullParameter(terminal, "terminal");
        Intrinsics.checkNotNullParameter(trxReff, "trxReff");
        return new Ticket(cardUid, name, cardExpirity, ticketExpirity, deposit, minBalance, listGate, regDb, version, cardNumber, balance, topupAmount, amount, point, report, cardType, bankType, bankTypeStr, bankTid, bankMid, benefitMember, isMember, historyCard, listDataTicketRedeemed, terminal, trxReff, cashOutOnly, acak);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Ticket)) {
            return false;
        }
        Ticket ticket = (Ticket) other;
        return Intrinsics.areEqual(this.cardUid, ticket.cardUid) && Intrinsics.areEqual(this.name, ticket.name) && Intrinsics.areEqual(this.cardExpirity, ticket.cardExpirity) && Intrinsics.areEqual(this.ticketExpirity, ticket.ticketExpirity) && this.deposit == ticket.deposit && this.minBalance == ticket.minBalance && Intrinsics.areEqual(this.listGate, ticket.listGate) && Intrinsics.areEqual(this.regDb, ticket.regDb) && this.version == ticket.version && Intrinsics.areEqual(this.cardNumber, ticket.cardNumber) && this.balance == ticket.balance && this.topupAmount == ticket.topupAmount && this.amount == ticket.amount && this.point == ticket.point && Intrinsics.areEqual(this.report, ticket.report) && this.cardType == ticket.cardType && this.bankType == ticket.bankType && Intrinsics.areEqual(this.bankTypeStr, ticket.bankTypeStr) && Intrinsics.areEqual(this.bankTid, ticket.bankTid) && Intrinsics.areEqual(this.bankMid, ticket.bankMid) && Intrinsics.areEqual(this.benefitMember, ticket.benefitMember) && this.isMember == ticket.isMember && Intrinsics.areEqual(this.historyCard, ticket.historyCard) && Intrinsics.areEqual(this.listDataTicketRedeemed, ticket.listDataTicketRedeemed) && Intrinsics.areEqual(this.terminal, ticket.terminal) && Intrinsics.areEqual(this.trxReff, ticket.trxReff) && this.cashOutOnly == ticket.cashOutOnly && this.acak == ticket.acak;
    }

    public int hashCode() {
        int iHashCode = ((((((((((((((((((((((((((((((((((((((((this.cardUid.hashCode() * 31) + this.name.hashCode()) * 31) + this.cardExpirity.hashCode()) * 31) + this.ticketExpirity.hashCode()) * 31) + Integer.hashCode(this.deposit)) * 31) + Integer.hashCode(this.minBalance)) * 31) + this.listGate.hashCode()) * 31) + this.regDb.hashCode()) * 31) + Integer.hashCode(this.version)) * 31) + this.cardNumber.hashCode()) * 31) + Integer.hashCode(this.balance)) * 31) + Integer.hashCode(this.topupAmount)) * 31) + Integer.hashCode(this.amount)) * 31) + Integer.hashCode(this.point)) * 31) + this.report.hashCode()) * 31) + Integer.hashCode(this.cardType)) * 31) + Integer.hashCode(this.bankType)) * 31) + this.bankTypeStr.hashCode()) * 31) + this.bankTid.hashCode()) * 31) + this.bankMid.hashCode()) * 31) + this.benefitMember.hashCode()) * 31;
        boolean z = this.isMember;
        ?? r1 = z;
        if (z) {
            r1 = 1;
        }
        int iHashCode2 = (((((((((iHashCode + r1) * 31) + this.historyCard.hashCode()) * 31) + this.listDataTicketRedeemed.hashCode()) * 31) + this.terminal.hashCode()) * 31) + this.trxReff.hashCode()) * 31;
        boolean z2 = this.cashOutOnly;
        return ((iHashCode2 + (z2 ? 1 : z2)) * 31) + Long.hashCode(this.acak);
    }

    public String toString() {
        StringBuilder sb = new StringBuilder("Ticket(cardUid=");
        sb.append(this.cardUid).append(", name=").append(this.name).append(", cardExpirity=").append(this.cardExpirity).append(", ticketExpirity=").append(this.ticketExpirity).append(", deposit=").append(this.deposit).append(", minBalance=").append(this.minBalance).append(", listGate=").append(this.listGate).append(", regDb=").append(this.regDb).append(", version=").append(this.version).append(", cardNumber=").append(this.cardNumber).append(", balance=").append(this.balance).append(", topupAmount=");
        sb.append(this.topupAmount).append(", amount=").append(this.amount).append(", point=").append(this.point).append(", report=").append(this.report).append(", cardType=").append(this.cardType).append(", bankType=").append(this.bankType).append(", bankTypeStr=").append(this.bankTypeStr).append(", bankTid=").append(this.bankTid).append(", bankMid=").append(this.bankMid).append(", benefitMember=").append(this.benefitMember).append(", isMember=").append(this.isMember).append(", historyCard=").append(this.historyCard);
        sb.append(", listDataTicketRedeemed=").append(this.listDataTicketRedeemed).append(", terminal=").append(this.terminal).append(", trxReff=").append(this.trxReff).append(", cashOutOnly=").append(this.cashOutOnly).append(", acak=").append(this.acak).append(')');
        return sb.toString();
    }

    public Ticket(String str, String str2, String str3, String str4, int i, int i2, List<Gate> list, String str5, int i3, String str6, int i4, int i5, int i6, int i7, String str7, int i8, int i9, String str8, String str9, String str10, String str11, boolean z, List<DataCard> list2, List<Gate> list3, String str12, String str13, boolean z2, long j) {
        Intrinsics.checkNotNullParameter(str, "cardUid");
        Intrinsics.checkNotNullParameter(str2, "name");
        Intrinsics.checkNotNullParameter(str3, "cardExpirity");
        Intrinsics.checkNotNullParameter(str4, "ticketExpirity");
        Intrinsics.checkNotNullParameter(list, "listGate");
        Intrinsics.checkNotNullParameter(str5, "regDb");
        Intrinsics.checkNotNullParameter(str6, "cardNumber");
        Intrinsics.checkNotNullParameter(str7, "report");
        Intrinsics.checkNotNullParameter(str8, "bankTypeStr");
        Intrinsics.checkNotNullParameter(str9, "bankTid");
        Intrinsics.checkNotNullParameter(str10, "bankMid");
        Intrinsics.checkNotNullParameter(str11, "benefitMember");
        Intrinsics.checkNotNullParameter(list2, "historyCard");
        Intrinsics.checkNotNullParameter(list3, "listDataTicketRedeemed");
        Intrinsics.checkNotNullParameter(str12, "terminal");
        Intrinsics.checkNotNullParameter(str13, "trxReff");
        this.cardUid = str;
        this.name = str2;
        this.cardExpirity = str3;
        this.ticketExpirity = str4;
        this.deposit = i;
        this.minBalance = i2;
        this.listGate = list;
        this.regDb = str5;
        this.version = i3;
        this.cardNumber = str6;
        this.balance = i4;
        this.topupAmount = i5;
        this.amount = i6;
        this.point = i7;
        this.report = str7;
        this.cardType = i8;
        this.bankType = i9;
        this.bankTypeStr = str8;
        this.bankTid = str9;
        this.bankMid = str10;
        this.benefitMember = str11;
        this.isMember = z;
        this.historyCard = list2;
        this.listDataTicketRedeemed = list3;
        this.terminal = str12;
        this.trxReff = str13;
        this.cashOutOnly = z2;
        this.acak = j;
    }

    public final String getCardUid() {
        return this.cardUid;
    }

    public final void setCardUid(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cardUid = str;
    }

    public final String getName() {
        return this.name;
    }

    public final void setName(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.name = str;
    }

    public final String getCardExpirity() {
        return this.cardExpirity;
    }

    public final void setCardExpirity(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cardExpirity = str;
    }

    public final String getTicketExpirity() {
        return this.ticketExpirity;
    }

    public final void setTicketExpirity(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.ticketExpirity = str;
    }

    public final int getDeposit() {
        return this.deposit;
    }

    public final void setDeposit(int i) {
        this.deposit = i;
    }

    public final int getMinBalance() {
        return this.minBalance;
    }

    public final void setMinBalance(int i) {
        this.minBalance = i;
    }

    public Ticket(String str, String str2, String str3, String str4, int i, int i2, List list, String str5, int i3, String str6, int i4, int i5, int i6, int i7, String str7, int i8, int i9, String str8, String str9, String str10, String str11, boolean z, List list2, List list3, String str12, String str13, boolean z2, long j, int i10, DefaultConstructorMarker defaultConstructorMarker) {
        this((i10 & 1) != 0 ? "" : str, (i10 & 2) != 0 ? "" : str2, (i10 & 4) != 0 ? "" : str3, (i10 & 8) != 0 ? "" : str4, (i10 & 16) != 0 ? 0 : i, (i10 & 32) != 0 ? 0 : i2, (i10 & 64) != 0 ? CollectionsKt.emptyList() : list, (i10 & WorkQueueKt.BUFFER_CAPACITY) != 0 ? "" : str5, (i10 & Config.X_DENSITY) != 0 ? 0 : i3, (i10 & 512) != 0 ? "" : str6, (i10 & 1024) != 0 ? 0 : i4, (i10 & 2048) != 0 ? 0 : i5, (i10 & ConstantsKt.DEFAULT_BLOCK_SIZE) != 0 ? 0 : i6, (i10 & ConstantsKt.DEFAULT_BUFFER_SIZE) != 0 ? 0 : i7, (i10 & 16384) != 0 ? "" : str7, (i10 & 32768) != 0 ? 0 : i8, (i10 & 65536) != 0 ? 0 : i9, (i10 & 131072) != 0 ? "" : str8, (i10 & 262144) != 0 ? "" : str9, (i10 & 524288) != 0 ? "" : str10, (i10 & 1048576) != 0 ? "" : str11, (i10 & 2097152) != 0 ? false : z, (i10 & 4194304) != 0 ? CollectionsKt.emptyList() : list2, (i10 & 8388608) != 0 ? CollectionsKt.emptyList() : list3, (i10 & 16777216) != 0 ? "" : str12, (i10 & 33554432) != 0 ? "" : str13, (i10 & 67108864) != 0 ? false : z2, (i10 & 134217728) != 0 ? 0L : j);
    }

    public final List<Gate> getListGate() {
        return this.listGate;
    }

    public final void setListGate(List<Gate> list) {
        Intrinsics.checkNotNullParameter(list, "<set-?>");
        this.listGate = list;
    }

    public final String getRegDb() {
        return this.regDb;
    }

    public final void setRegDb(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.regDb = str;
    }

    public final int getVersion() {
        return this.version;
    }

    public final void setVersion(int i) {
        this.version = i;
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final void setCardNumber(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cardNumber = str;
    }

    public final int getBalance() {
        return this.balance;
    }

    public final void setBalance(int i) {
        this.balance = i;
    }

    public final int getTopupAmount() {
        return this.topupAmount;
    }

    public final void setTopupAmount(int i) {
        this.topupAmount = i;
    }

    public final int getAmount() {
        return this.amount;
    }

    public final void setAmount(int i) {
        this.amount = i;
    }

    public final int getPoint() {
        return this.point;
    }

    public final void setPoint(int i) {
        this.point = i;
    }

    public final String getReport() {
        return this.report;
    }

    public final void setReport(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.report = str;
    }

    public final int getCardType() {
        return this.cardType;
    }

    public final void setCardType(int i) {
        this.cardType = i;
    }

    public final int getBankType() {
        return this.bankType;
    }

    public final void setBankType(int i) {
        this.bankType = i;
    }

    public final String getBankTypeStr() {
        return this.bankTypeStr;
    }

    public final void setBankTypeStr(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.bankTypeStr = str;
    }

    public final String getBankTid() {
        return this.bankTid;
    }

    public final void setBankTid(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.bankTid = str;
    }

    public final String getBankMid() {
        return this.bankMid;
    }

    public final void setBankMid(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.bankMid = str;
    }

    public final String getBenefitMember() {
        return this.benefitMember;
    }

    public final void setBenefitMember(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.benefitMember = str;
    }

    public final boolean isMember() {
        return this.isMember;
    }

    public final void setMember(boolean z) {
        this.isMember = z;
    }

    public final List<DataCard> getHistoryCard() {
        return this.historyCard;
    }

    public final void setHistoryCard(List<DataCard> list) {
        Intrinsics.checkNotNullParameter(list, "<set-?>");
        this.historyCard = list;
    }

    public final List<Gate> getListDataTicketRedeemed() {
        return this.listDataTicketRedeemed;
    }

    public final void setListDataTicketRedeemed(List<Gate> list) {
        Intrinsics.checkNotNullParameter(list, "<set-?>");
        this.listDataTicketRedeemed = list;
    }

    public final String getTerminal() {
        return this.terminal;
    }

    public final void setTerminal(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.terminal = str;
    }

    public final String getTrxReff() {
        return this.trxReff;
    }

    public final void setTrxReff(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.trxReff = str;
    }

    public final boolean getCashOutOnly() {
        return this.cashOutOnly;
    }

    public final void setCashOutOnly(boolean z) {
        this.cashOutOnly = z;
    }

    public final long getAcak() {
        return this.acak;
    }

    public final void setAcak(long j) {
        this.acak = j;
    }

    @Metadata(d1 = {"\u0000\u0012\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0002\b\u0002\n\u0002\u0018\u0002\n\u0000\b\u0086\u0003\u0018\u00002\u00020\u0001B\u0007\b\u0002¢\u0006\u0002\u0010\u0002J\u0006\u0010\u0003\u001a\u00020\u0004¨\u0006\u0005"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/Ticket$Companion;", "", "()V", "getEmptyTicket", "Lid/mdd/mifare_mdd_lib/model/Ticket;", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
    public static final class Companion {
        public Companion(DefaultConstructorMarker defaultConstructorMarker) {
            this();
        }

        private Companion() {
        }

        public final Ticket getEmptyTicket() {
            return new Ticket("", "", "", "", 0, 0, CollectionsKt.emptyList(), null, 0, null, 0, 0, 0, 0, null, 0, 0, null, null, null, null, false, null, null, null, null, false, 0L, 268435328, null);
        }
    }
}
