package id.mdd.mifare_mdd_lib;

import com.medicom.dudikov.mybanklibrary.mddMoneyLib;
import com.medicom.dudikov.mybanklibrary.readerLib;
import com.medicom.organicdrv.OrganicDriver;
import com.medicom.organicdrv.utilsLib;
import com.sunmi.scan.Config;
import id.mdd.mifare_mdd_lib.model.Gate;
import id.mdd.mifare_mdd_lib.model.Ticket;
import id.mdd.mifare_mdd_lib.model.TicketingCode;
import id.mdd.mifare_mdd_lib.model.TicketingResult;
import id.mdd.mifare_mdd_lib.model.api.ApiGeneralResponse;
import id.mdd.mifare_mdd_lib.model.api.CardInfoRequest;
import id.mdd.mifare_mdd_lib.model.api.CardRedeemTicketRequest;
import id.mdd.mifare_mdd_lib.model.historycard.DataCard;
import id.mdd.mifare_mdd_lib.services.ApiUtils;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;
import kotlin.Metadata;
import kotlin.ResultKt;
import kotlin.UInt;
import kotlin.Unit;
import kotlin.collections.CollectionsKt;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.intrinsics.IntrinsicsKt;
import kotlin.coroutines.jvm.internal.Boxing;
import kotlin.coroutines.jvm.internal.ContinuationImpl;
import kotlin.coroutines.jvm.internal.DebugMetadata;
import kotlin.coroutines.jvm.internal.SuspendLambda;
import kotlin.io.ConstantsKt;
import kotlin.jvm.functions.Function2;
import kotlin.jvm.internal.Intrinsics;
import kotlin.text.CharsKt;
import kotlin.text.StringsKt;
import kotlinx.coroutines.BuildersKt__BuildersKt;
import kotlinx.coroutines.BuildersKt__Builders_commonKt;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.DelayKt;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.scheduling.WorkQueueKt;
import okio.ByteString;

@Metadata(d1 = {"\u0000p\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0010\u000b\n\u0002\b\u0005\n\u0002\u0010\b\n\u0002\b\u0004\n\u0002\u0018\u0002\n\u0002\b\n\n\u0002\u0018\u0002\n\u0002\b\b\n\u0002\u0018\u0002\n\u0002\b\u0005\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0010!\n\u0002\b\u000e\n\u0002\u0010\u000e\n\u0002\b\u0007\n\u0002\u0010\u0002\n\u0002\b\r\n\u0002\u0010\u0015\n\u0002\b\u0006\n\u0002\u0010 \n\u0000\n\u0002\u0010\t\n\u0002\b#\u0018\u00002\u00020\u0001B\r\u0012\u0006\u0010\u0002\u001a\u00020\u0003¢\u0006\u0002\u0010\u0004JB\u0010;\u001a\u00020\u00062\u0006\u0010<\u001a\u00020=2\u0006\u0010>\u001a\u00020\u00062\u0006\u0010?\u001a\u00020\u00062\u0006\u0010@\u001a\u00020\u00062\u0006\u0010A\u001a\u00020\u00062\b\b\u0002\u0010B\u001a\u00020\u00062\u0006\u0010C\u001a\u00020%H\u0002J\u0016\u0010D\u001a\u00020E2\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010G\u001a\u00020\fJ\u0016\u0010H\u001a\u00020%2\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010I\u001a\u00020\fJ \u0010J\u001a\u00020\u00062\u0006\u0010<\u001a\u00020=2\u0006\u0010K\u001a\u00020\f2\u0006\u0010C\u001a\u00020%H\u0002J*\u0010L\u001a\u00020%2\u0006\u0010>\u001a\u00020\u00062\u0006\u0010M\u001a\u00020\u00062\u0006\u0010@\u001a\u00020\u00062\b\b\u0002\u0010N\u001a\u00020=H\u0003J(\u0010O\u001a\u00020E2\u0006\u0010P\u001a\u00020\u00062\u0006\u0010>\u001a\u00020\u00062\u0006\u0010M\u001a\u00020\u00062\u0006\u0010@\u001a\u00020\u0006H\u0007J \u0010Q\u001a\u00020\u00062\u0006\u0010<\u001a\u00020=2\u0006\u0010R\u001a\u00020S2\u0006\u0010C\u001a\u00020%H\u0002J \u0010T\u001a\u00020\u00062\u0006\u0010<\u001a\u00020=2\u0006\u0010R\u001a\u00020S2\u0006\u0010C\u001a\u00020%H\u0002J \u0010U\u001a\u00020\u00062\u0006\u0010<\u001a\u00020=2\u0006\u0010R\u001a\u00020S2\u0006\u0010C\u001a\u00020%H\u0002J \u0010V\u001a\u00020\u00062\u0006\u0010<\u001a\u00020=2\u0006\u0010R\u001a\u00020S2\u0006\u0010C\u001a\u00020%H\u0003J$\u0010W\u001a\u00020E2\u0006\u0010X\u001a\u00020\u00062\f\u0010Y\u001a\b\u0012\u0004\u0012\u00020\u001c0Z2\u0006\u0010[\u001a\u00020\\J/\u0010]\u001a\u00020%2\u0006\u0010X\u001a\u00020\u00062\f\u0010Y\u001a\b\u0012\u0004\u0012\u00020\u001c0Z2\u0006\u0010[\u001a\u00020\\H\u0086@ø\u0001\u0000¢\u0006\u0002\u0010^J\u000e\u0010_\u001a\u00020E2\u0006\u0010F\u001a\u00020\u001cJ\u000e\u0010`\u001a\u00020%2\u0006\u0010F\u001a\u00020\u001cJ\u0018\u0010a\u001a\u00020E2\u0006\u0010<\u001a\u00020=2\u0006\u0010R\u001a\u00020SH\u0002J\u0006\u0010b\u001a\u00020EJ\u0006\u0010c\u001a\u00020%J\u000e\u0010d\u001a\u00020E2\u0006\u0010F\u001a\u00020\u001cJ\u000e\u0010e\u001a\u00020%2\u0006\u0010F\u001a\u00020\u001cJ\u001e\u0010f\u001a\u00020E2\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010g\u001a\u00020\f2\u0006\u0010h\u001a\u00020\fJ\u001e\u0010i\u001a\u00020%2\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010g\u001a\u00020\f2\u0006\u0010h\u001a\u00020\fJ\u0016\u0010j\u001a\u00020E2\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010k\u001a\u00020\u0006J\u0016\u0010l\u001a\u00020%2\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010k\u001a\u00020\u0006J\u0016\u0010m\u001a\u00020E2\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010I\u001a\u00020\fJ\u0016\u0010n\u001a\u00020%2\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010I\u001a\u00020\fJ \u0010o\u001a\u00020\u00062\u0006\u0010<\u001a\u00020=2\u0006\u0010p\u001a\u00020\f2\u0006\u0010R\u001a\u00020SH\u0002J\u0016\u0010q\u001a\u00020E2\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010r\u001a\u00020\fJ\u0016\u0010s\u001a\u00020%2\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010I\u001a\u00020\fJ\u0018\u0010t\u001a\u00020E2\u0006\u0010F\u001a\u00020\u001c2\b\b\u0002\u0010u\u001a\u00020\u0006J#\u0010v\u001a\u00020%2\u0006\u0010F\u001a\u00020\u001c2\b\b\u0002\u0010u\u001a\u00020\u0006H\u0086@ø\u0001\u0000¢\u0006\u0002\u0010wJ\u0018\u0010x\u001a\u00020\u00062\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010C\u001a\u00020%H\u0002J\u0016\u0010y\u001a\u00020E2\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010r\u001a\u00020\fJ\u0016\u0010z\u001a\u00020%2\u0006\u0010F\u001a\u00020\u001c2\u0006\u0010I\u001a\u00020\fJ)\u0010{\u001a\u00020\u00062\u0006\u0010<\u001a\u00020=2\u0006\u0010|\u001a\u00020\f2\u0006\u0010}\u001a\u00020=H\u0082@ø\u0001\u0000¢\u0006\u0002\u0010~R\u001a\u0010\u0005\u001a\u00020\u0006X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0007\u0010\b\"\u0004\b\t\u0010\nR\u000e\u0010\u000b\u001a\u00020\fX\u0082\u000e¢\u0006\u0002\n\u0000R\u001a\u0010\r\u001a\u00020\u0006X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000e\u0010\b\"\u0004\b\u000f\u0010\nR\u000e\u0010\u0010\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u0010\u0012\u001a\u00020\fX\u0082\u000e¢\u0006\u0002\n\u0000R\u001a\u0010\u0013\u001a\u00020\fX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0014\u0010\u0015\"\u0004\b\u0016\u0010\u0017R\u000e\u0010\u0018\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u0010\u0019\u001a\u00020\fX\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u0010\u001a\u001a\u00020\fX\u0082\u000e¢\u0006\u0002\n\u0000R\u001a\u0010\u001b\u001a\u00020\u001cX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001d\u0010\u001e\"\u0004\b\u001f\u0010 R\u001a\u0010!\u001a\u00020\u001cX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\"\u0010\u001e\"\u0004\b#\u0010 R\u001a\u0010$\u001a\u00020%X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b&\u0010'\"\u0004\b(\u0010)R\u000e\u0010\u0002\u001a\u00020\u0003X\u0082\u0004¢\u0006\u0002\n\u0000R\u000e\u0010*\u001a\u00020+X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u0010,\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R \u0010-\u001a\b\u0012\u0004\u0012\u00020\u001c0.X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b/\u00100\"\u0004\b1\u00102R\u000e\u00103\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u00104\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u00105\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u00106\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u00107\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u00108\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u00109\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u0010:\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000\u0082\u0002\u0004\n\u0002\b\u0019¨\u0006\u007f"}, d2 = {"Lid/mdd/mifare_mdd_lib/MifareTicketingV3;", "", "lib", "Lid/mdd/mifare_mdd_lib/MifareTicketing;", "(Lid/mdd/mifare_mdd_lib/MifareTicketing;)V", "acceptConfirmation", "", "getAcceptConfirmation", "()Z", "setAcceptConfirmation", "(Z)V", "cSessionId", "", "cancelConfirmation", "getCancelConfirmation", "setCancelConfirmation", "deductBalanceCardJob", "Lkotlinx/coroutines/Job;", "fCardType", "fTimeOut", "getFTimeOut", "()I", "setFTimeOut", "(I)V", "getCardInfoJob", "hostCardExpirity", "hostCardExtendExpirity", "lastCard", "Lid/mdd/mifare_mdd_lib/model/Ticket;", "getLastCard", "()Lid/mdd/mifare_mdd_lib/model/Ticket;", "setLastCard", "(Lid/mdd/mifare_mdd_lib/model/Ticket;)V", "lastCardBeforeFunction", "getLastCardBeforeFunction", "setLastCardBeforeFunction", "lastResult", "Lid/mdd/mifare_mdd_lib/model/TicketingResult;", "getLastResult", "()Lid/mdd/mifare_mdd_lib/model/TicketingResult;", "setLastResult", "(Lid/mdd/mifare_mdd_lib/model/TicketingResult;)V", "mExecutors", "Ljava/util/concurrent/ExecutorService;", "multiBindingJob", "multiBindingList", "", "getMultiBindingList", "()Ljava/util/List;", "setMultiBindingList", "(Ljava/util/List;)V", "postPersoCardPOSJob", "readMifareCardAllBlockJob", "redeemTicketJob", "refundCardJob", "refundDepositBalanceCardJob", "topupBalanceCardJob", "topupTicketJob", "voidBalanceCardJob", "checkHostValidation", "libFn", "", "isCheckValidation", "isCheckMinExpiry", "isCheckListHistory", "isGetExpCardFromHostValidation", "isGetExtendedExpCardFromHostValidation", "result", "deductBalanceCard", "", "lastCardFromApp", "deductAmount", "deductBalanceCardTask", "amount", "findCard", "timeout", "getAllInfoTicket", "isCheckMin", "uid", "getCardInfo", "isSync", "getCardInfoNative", "errorCode", "", "getCardType", "getRegDB", "getTicketListAndQty", "multiBinding", "cardValidation", "listCard", "", "delayError", "", "multiBindingTask", "(ZLjava/util/List;JLkotlin/coroutines/Continuation;)Ljava/lang/Object;", "postPersoCardPOS", "postPersoCardPOSTask", "raiseAppTrxCounter", "readMifareCardAllBlock", "readMifareCardAllBlockTask", "redeemMultiTicket", "redeemMultiTicketTask", "redeemTicket", "gate", "quantity", "redeemTicketTask", "refundCard", "cashOutOnly", "refundCardTask", "refundDepositBalanceCard", "refundDepositBalanceCardTask", "setCardType", "cardType", "topupBalanceCard", "topUpAmount", "topupBalanceCardTask", "topupTicket", "isMulti", "topupTicketTask", "(Lid/mdd/mifare_mdd_lib/model/Ticket;ZLkotlin/coroutines/Continuation;)Ljava/lang/Object;", "validateLastCardUID", "voidBalanceCard", "voidBalanceCardTask", "waitConfirmation", "delayInSec", "messageToShow", "(Ljava/lang/String;ILjava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class MifareTicketingV3 {
    private boolean acceptConfirmation;
    private int cSessionId;
    private boolean cancelConfirmation;
    private Job deductBalanceCardJob;
    private int fCardType;
    private int fTimeOut;
    private Job getCardInfoJob;
    private int hostCardExpirity;
    private int hostCardExtendExpirity;
    private Ticket lastCard;
    private Ticket lastCardBeforeFunction;
    private TicketingResult lastResult;
    private final MifareTicketing lib;
    private ExecutorService mExecutors;
    private Job multiBindingJob;
    private List<Ticket> multiBindingList;
    private Job postPersoCardPOSJob;
    private Job readMifareCardAllBlockJob;
    private Job redeemTicketJob;
    private Job refundCardJob;
    private Job refundDepositBalanceCardJob;
    private Job topupBalanceCardJob;
    private Job topupTicketJob;
    private Job voidBalanceCardJob;

    @Metadata(k = 3, mv = {1, 6, 0}, xi = 48)
    @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3", f = "MifareTicketingV3.kt", i = {0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 2, 2, 2, 2, 2, 3, 3, 3, 3, 3, 3, 3, 3, 3, 4, 4, 4, 4, 4, 4, 4, 4, 4, 5, 5, 5, 5, 5, 5, 5, 5, 5, 6, 6, 6, 6, 6, 6, 6, 6, 6, 7, 7, 7, 7, 7, 7, 7, 7, 7, 8, 8, 8, 8, 8, 8, 8, 8, 8, 9, 9, 9, 9, 9, 9, 9, 9, 9, 10, 10, 10, 10, 10, 10, 10, 10, 10, 11, 11, 11, 11, 11, 11, 11, 11, 11, 12, 12, 12, 12, 12, 12, 12, 12, 12, 13, 13, 13, 13, 13, 13, 13, 13, 13, 14, 14, 14, 14, 14, 14, 14, 14, 14, 15, 15, 15, 15, 15, 15, 15, 15, 15, 16, 16, 16, 16, 16, 16, 16, 16, 16, 17, 17, 17, 17, 17, 17, 17}, l = {2023, 2025, 2028, 2054, 2084, 2094, 2108, 2110, 2120, 2129, 2138, 2152, 2176, 2186, 2200, 2202, 2213, 2225}, m = "multiBindingTask", n = {"this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "card", "cardValidation", "delayError", "totalCard", "count", "isFinished", "this", "libFn", "result", "cardValidation", "delayError", "totalCard", "count"}, s = {"L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "L$4", "Z$0", "J$0", "I$0", "I$1", "I$2", "L$0", "L$1", "L$2", "Z$0", "J$0", "I$0", "I$1"})
    static final class C00691 extends ContinuationImpl {
        int I$0;
        int I$1;
        int I$2;
        long J$0;
        Object L$0;
        Object L$1;
        Object L$2;
        Object L$3;
        Object L$4;
        boolean Z$0;
        int label;
        Object result;

        C00691(Continuation<? super C00691> continuation) {
            super(continuation);
        }

        @Override
        public final Object invokeSuspend(Object obj) {
            this.result = obj;
            this.label |= Integer.MIN_VALUE;
            return MifareTicketingV3.this.multiBindingTask(false, null, 0L, this);
        }
    }

    @Metadata(k = 3, mv = {1, 6, 0}, xi = 48)
    @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3", f = "MifareTicketingV3.kt", i = {0, 0, 0, 0, 0}, l = {894}, m = "topupTicketTask", n = {"this", "libFn", "result", "errorCode", "isMulti"}, s = {"L$0", "L$1", "L$2", "L$3", "Z$0"})
    static final class C00701 extends ContinuationImpl {
        Object L$0;
        Object L$1;
        Object L$2;
        Object L$3;
        boolean Z$0;
        int label;
        Object result;

        C00701(Continuation<? super C00701> continuation) {
            super(continuation);
        }

        @Override
        public final Object invokeSuspend(Object obj) {
            this.result = obj;
            this.label |= Integer.MIN_VALUE;
            return MifareTicketingV3.this.topupTicketTask(null, false, this);
        }
    }

    @Metadata(k = 3, mv = {1, 6, 0}, xi = 48)
    @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3", f = "MifareTicketingV3.kt", i = {0, 0, 0, 0, 0}, l = {2250}, m = "waitConfirmation", n = {"this", "libFn", "messageToShow", "delayInSec", "timeout"}, s = {"L$0", "L$1", "L$2", "I$0", "I$2"})
    static final class C00711 extends ContinuationImpl {
        int I$0;
        int I$1;
        int I$2;
        Object L$0;
        Object L$1;
        Object L$2;
        int label;
        Object result;

        C00711(Continuation<? super C00711> continuation) {
            super(continuation);
        }

        @Override
        public final Object invokeSuspend(Object obj) {
            this.result = obj;
            this.label |= Integer.MIN_VALUE;
            return MifareTicketingV3.this.waitConfirmation(null, 0, null, this);
        }
    }

    public MifareTicketingV3(MifareTicketing mifareTicketing) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketing, "lib");
        this.lib = mifareTicketing;
        ExecutorService executorServiceNewFixedThreadPool = Executors.newFixedThreadPool(2);
        Intrinsics.checkNotNullExpressionValue(executorServiceNewFixedThreadPool, "newFixedThreadPool(2)");
        this.mExecutors = executorServiceNewFixedThreadPool;
        BuildersKt__BuildersKt.runBlocking$default(null, new AnonymousClass1(null), 1, null);
        this.fCardType = OrganicDriver.CARDTYPE_MIFARE;
        this.fTimeOut = 5000;
        this.lastResult = new TicketingResult(null, 0, null, null, 15, null);
        this.lastCard = Ticket.INSTANCE.getEmptyTicket();
        this.lastCardBeforeFunction = Ticket.INSTANCE.getEmptyTicket();
        this.multiBindingList = new ArrayList();
    }

    @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
    @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$1", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
    static final class AnonymousClass1 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
        private Object L$0;
        int label;

        AnonymousClass1(Continuation<? super AnonymousClass1> continuation) {
            super(2, continuation);
        }

        @Override
        public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
            AnonymousClass1 anonymousClass1 = MifareTicketingV3.this.new AnonymousClass1(continuation);
            anonymousClass1.L$0 = obj;
            return anonymousClass1;
        }

        @Override
        public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
            return ((AnonymousClass1) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$1$1", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class C00381 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            C00381(Continuation<? super C00381> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new C00381(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((C00381) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Override
        public final Object invokeSuspend(Object obj) throws Throwable {
            IntrinsicsKt.getCOROUTINE_SUSPENDED();
            if (this.label != 0) {
                throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
            }
            ResultKt.throwOnFailure(obj);
            CoroutineScope coroutineScope = (CoroutineScope) this.L$0;
            MifareTicketingV3.this.getCardInfoJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new C00381(null), 3, null);
            MifareTicketingV3.this.postPersoCardPOSJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass2(null), 3, null);
            MifareTicketingV3.this.topupTicketJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass3(null), 3, null);
            MifareTicketingV3.this.topupBalanceCardJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass4(null), 3, null);
            MifareTicketingV3.this.voidBalanceCardJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass5(null), 3, null);
            MifareTicketingV3.this.redeemTicketJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass6(null), 3, null);
            MifareTicketingV3.this.deductBalanceCardJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass7(null), 3, null);
            MifareTicketingV3.this.refundCardJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass8(null), 3, null);
            MifareTicketingV3.this.refundDepositBalanceCardJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass9(null), 3, null);
            MifareTicketingV3.this.readMifareCardAllBlockJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass10(null), 3, null);
            MifareTicketingV3.this.multiBindingJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass11(null), 3, null);
            return Unit.INSTANCE;
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$1$2", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass2 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass2(Continuation<? super AnonymousClass2> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass2(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass2) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$1$3", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass3 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass3(Continuation<? super AnonymousClass3> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass3(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass3) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$1$4", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass4 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass4(Continuation<? super AnonymousClass4> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass4(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass4) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$1$5", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass5 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass5(Continuation<? super AnonymousClass5> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass5(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass5) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$1$6", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass6 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass6(Continuation<? super AnonymousClass6> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass6(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass6) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$1$7", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass7 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass7(Continuation<? super AnonymousClass7> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass7(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass7) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$1$8", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass8 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass8(Continuation<? super AnonymousClass8> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass8(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass8) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$1$9", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass9 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass9(Continuation<? super AnonymousClass9> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass9(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass9) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$1$10", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass10 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass10(Continuation<? super AnonymousClass10> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass10(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass10) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$1$11", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass11 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass11(Continuation<? super AnonymousClass11> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass11(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass11) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }
    }

    public final int getFTimeOut() {
        return this.fTimeOut;
    }

    public final void setFTimeOut(int i) {
        this.fTimeOut = i;
    }

    public final boolean getCancelConfirmation() {
        return this.cancelConfirmation;
    }

    public final void setCancelConfirmation(boolean z) {
        this.cancelConfirmation = z;
    }

    public final boolean getAcceptConfirmation() {
        return this.acceptConfirmation;
    }

    public final void setAcceptConfirmation(boolean z) {
        this.acceptConfirmation = z;
    }

    public final TicketingResult getLastResult() {
        return this.lastResult;
    }

    public final void setLastResult(TicketingResult ticketingResult) {
        Intrinsics.checkNotNullParameter(ticketingResult, "<set-?>");
        this.lastResult = ticketingResult;
    }

    public final Ticket getLastCard() {
        return this.lastCard;
    }

    public final void setLastCard(Ticket ticket) {
        Intrinsics.checkNotNullParameter(ticket, "<set-?>");
        this.lastCard = ticket;
    }

    public final Ticket getLastCardBeforeFunction() {
        return this.lastCardBeforeFunction;
    }

    public final void setLastCardBeforeFunction(Ticket ticket) {
        Intrinsics.checkNotNullParameter(ticket, "<set-?>");
        this.lastCardBeforeFunction = ticket;
    }

    public final List<Ticket> getMultiBindingList() {
        return this.multiBindingList;
    }

    public final void setMultiBindingList(List<Ticket> list) {
        Intrinsics.checkNotNullParameter(list, "<set-?>");
        this.multiBindingList = list;
    }

    private final boolean getTicketListAndQty(String libFn, int[] errorCode, TicketingResult result) {
        final ArrayList arrayList = new ArrayList();
        String[] strArr = new String[1];
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGateGetData", "Try GetTicketList");
        mddMoneyLib mddLib = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib);
        if (!mddLib.mddTicketingGateGetData(strArr, new String[1], errorCode)) {
            result.setCode(TicketingCode.ERROR_GET_TICKET_LIST);
            result.setReaderCode(errorCode[0]);
            String string = Integer.toString(result.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            result.setMessage(Intrinsics.stringPlus("Get TicketList Error ", string));
            return false;
        }
        String str = strArr[0];
        Intrinsics.checkNotNull(str);
        List<String> listChunked = MifareTicketingKt.chunked(str, 2);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGateGetData", "Success", Intrinsics.stringPlus("listTicketCode ", listChunked));
        for (final String str2 : listChunked) {
            if (!Intrinsics.areEqual(str2, "FF")) {
                this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGateGetQuotas", Intrinsics.stringPlus("Try GetQty TicketCode ", str2));
                mddMoneyLib mddLib2 = this.lib.getMddLib();
                Integer numValueOf = mddLib2 == null ? null : Integer.valueOf(mddLib2.mddTicketingGateGetQuotas(Integer.parseInt(str2, CharsKt.checkRadix(16)), this.cSessionId, errorCode));
                this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGateGetQuotas", "TicketCode " + str2 + ", Qty " + numValueOf);
                if (IntStream.range(0, arrayList.size()).filter(new IntPredicate() {
                    @Override
                    public final boolean test(int i) {
                        return MifareTicketingV3.m377getTicketListAndQty$lambda0(arrayList, str2, i);
                    }
                }).findFirst().orElse(-1) == -1) {
                    int i = Integer.parseInt(str2, CharsKt.checkRadix(16));
                    Intrinsics.checkNotNull(numValueOf);
                    arrayList.add(new Gate(i, numValueOf.intValue()));
                }
            }
        }
        this.lastCard.setListGate(arrayList);
        result.setTicket(this.lastCard);
        return true;
    }

    public static final boolean m377getTicketListAndQty$lambda0(List list, String str, int i) {
        Intrinsics.checkNotNullParameter(list, "$listGate");
        Intrinsics.checkNotNullParameter(str, "$i");
        return ((Gate) list.get(i)).getKodeGate() == Integer.parseInt(str, CharsKt.checkRadix(16));
    }

    private final boolean getRegDB(String libFn, int[] errorCode, TicketingResult result) {
        String[] strArr = new String[1];
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGetRegDbJNI", "Try mddTicketingGetRegDbJNI");
        mddMoneyLib mddLib = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib);
        if (!mddLib.mddTicketingGetRegDbJNI(strArr, errorCode)) {
            result.setCode(TicketingCode.ERROR_GET_REG_DB);
            result.setReaderCode(errorCode[0]);
            String string = Integer.toString(result.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            result.setMessage(Intrinsics.stringPlus("Get REG DB Error ", string));
            return false;
        }
        this.lastCard.setRegDb(String.valueOf(strArr[0]));
        result.setTicket(this.lastCard);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGetRegDbJNI", "Success", Intrinsics.stringPlus("REG DB: ", this.lastCard.getRegDb()));
        return true;
    }

    static boolean checkHostValidation$default(MifareTicketingV3 mifareTicketingV3, String str, boolean z, boolean z2, boolean z3, boolean z4, boolean z5, TicketingResult ticketingResult, int i, Object obj) {
        return mifareTicketingV3.checkHostValidation(str, z, z2, z3, z4, (i & 32) != 0 ? false : z5, ticketingResult);
    }

    private final boolean checkHostValidation(String libFn, boolean isCheckValidation, boolean isCheckMinExpiry, boolean isCheckListHistory, boolean isGetExpCardFromHostValidation, boolean isGetExtendedExpCardFromHostValidation, TicketingResult result) {
        this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("isCheckValidation ", Boolean.valueOf(isCheckValidation)), "Try validateMifareCard");
        if (isCheckValidation) {
            MifareTicketing mifareTicketing = this.lib;
            String cardNumber = this.lastCard.getCardNumber();
            String strSubstring = this.lastCard.getCardUid().substring(0, 8);
            Intrinsics.checkNotNullExpressionValue(strSubstring, "this as java.lang.String…ing(startIndex, endIndex)");
            String strValidateMifareCard = mifareTicketing.validateMifareCard(cardNumber, strSubstring);
            this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("hostValidationResult ", strValidateMifareCard));
            List listSplit$default = StringsKt.split$default((CharSequence) strValidateMifareCard, new String[]{","}, false, 0, 6, (Object) null);
            if (!StringsKt.equals((String) listSplit$default.get(0), "isValid", true)) {
                result.setCode(TicketingCode.ERROR_INVALID_CARD);
                result.setReaderCode(5);
                result.setMessage("Host Validation Failed");
                return false;
            }
            this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("isGetExpCardFromHostValidation ", Boolean.valueOf(isGetExpCardFromHostValidation)));
            if (isGetExpCardFromHostValidation) {
                if (listSplit$default.size() > 2) {
                    this.hostCardExpirity = Integer.parseInt((String) listSplit$default.get(2));
                } else {
                    result.setCode(TicketingCode.ERROR_HOST_VALIDATION_FAILED);
                    result.setReaderCode(65535);
                    result.setMessage(Intrinsics.stringPlus("Host Validation Failed, size Result < 2 => ", Integer.valueOf(listSplit$default.size())));
                    return false;
                }
            }
            this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("isGetExtendedExpCardFromHostValidation ", Boolean.valueOf(isGetExtendedExpCardFromHostValidation)));
            if (isGetExtendedExpCardFromHostValidation) {
                if (listSplit$default.size() > 3) {
                    this.hostCardExtendExpirity = Integer.parseInt((String) listSplit$default.get(3));
                } else {
                    result.setCode(TicketingCode.ERROR_HOST_VALIDATION_FAILED);
                    result.setReaderCode(65535);
                    result.setMessage(Intrinsics.stringPlus("Host Validation Failed, size Result < 3 => ", Integer.valueOf(listSplit$default.size())));
                    return false;
                }
            }
        }
        this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("isCheckMinExpiry ", Boolean.valueOf(isCheckMinExpiry)));
        if (isCheckMinExpiry) {
            this.lib.getCallback().onProcessRunnning(libFn, "", "Try validateMinExpiryCard");
            if (!this.lib.validateMinExpiryCard(this.lastCard)) {
                result.setCode(TicketingCode.ERROR_BROKEN_CARD);
                result.setReaderCode(20489);
                result.setMessage("BROKEN CARD");
                return false;
            }
        }
        this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("isCheckListHistory ", Boolean.valueOf(isCheckListHistory)));
        if (isCheckListHistory) {
            this.lib.getCallback().onProcessRunnning(libFn, "", "Try getCardHistory");
            ApiUtils apiUtils = this.lib.getApiUtils();
            String cardNumber2 = this.lastCard.getCardNumber();
            Intrinsics.checkNotNull(cardNumber2);
            List<DataCard> cardHistoryRequest = apiUtils.getCardHistoryRequest(cardNumber2, "5");
            if (cardHistoryRequest != null) {
                this.lastCard.setHistoryCard(cardHistoryRequest);
                result.setTicket(this.lastCard);
            }
            this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("getCardHistory: ", cardHistoryRequest));
        }
        return true;
    }

    private final boolean getCardInfoNative(String libFn, int[] errorCode, TicketingResult result) {
        int[] iArr = new int[1];
        int[] iArr2 = new int[1];
        int[] iArr3 = new int[1];
        int[] iArr4 = new int[1];
        int[] iArr5 = new int[1];
        int[] iArr6 = new int[1];
        String[] strArr = new String[1];
        String[] strArr2 = new String[1];
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingCardInfoJNI", "Try GetCardInfo");
        mddMoneyLib mddLib = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib);
        if (!mddLib.mddTicketingCardInfoJNI(strArr, iArr, iArr2, new int[1], iArr3, iArr4, strArr2, iArr5, iArr6, errorCode)) {
            result.setCode(TicketingCode.ERROR_CARD_INFO);
            result.setReaderCode(errorCode[0]);
            String string = Integer.toString(errorCode[0], CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            result.setMessage(Intrinsics.stringPlus("CardInfoError: ", string));
            return false;
        }
        int iM491constructorimpl = UInt.m491constructorimpl(iArr3[0]);
        int iM491constructorimpl2 = UInt.m491constructorimpl(iArr4[0]);
        Ticket ticket = this.lastCard;
        String str = strArr2[0];
        Intrinsics.checkNotNull(str);
        ticket.setName(str);
        this.lastCard.setCardExpirity(MifareTicketing$$ExternalSyntheticBackport0.m(iM491constructorimpl, 10));
        this.lastCard.setTicketExpirity(MifareTicketing$$ExternalSyntheticBackport0.m(iM491constructorimpl2, 10));
        this.lastCard.setDeposit(iArr5[0]);
        this.lastCard.setMinBalance(iArr6[0]);
        this.lastCard.setPoint(iArr2[0]);
        this.lastCard.setBalance(iArr[0]);
        this.lastCard.setCardNumber(String.valueOf(strArr[0]));
        Ticket ticket2 = this.lastCard;
        String str2 = this.lib.getInitParameter().get("mifare_mid");
        if (str2 == null) {
            str2 = "0000000000000000";
        }
        ticket2.setBankMid(str2);
        Ticket ticket3 = this.lastCard;
        String str3 = this.lib.getInitParameter().get("mifare_tid");
        ticket3.setBankTid(str3 != null ? str3 : "0000000000000000");
        String cardNumber = this.lastCard.getCardNumber();
        Integer numValueOf = null;
        if (cardNumber != null) {
            String strSubstring = cardNumber.substring(6, 8);
            Intrinsics.checkNotNullExpressionValue(strSubstring, "this as java.lang.String…ing(startIndex, endIndex)");
            if (strSubstring != null) {
                numValueOf = Integer.valueOf(Integer.parseInt(strSubstring));
            }
        }
        int iIntValue = numValueOf.intValue();
        this.lastCard.setMember(90 <= iIntValue && iIntValue < 100);
        result.setTicket(this.lastCard);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingCardInfoJNI", "Success", Intrinsics.stringPlus("GetCardInfo ", this.lastCard));
        return true;
    }

    private final boolean getCardType(String libFn, int[] errorCode, TicketingResult result) {
        int[] iArr = {this.fCardType};
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGetCardType", "Try GetCardType");
        mddMoneyLib mddLib = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib);
        if (!mddLib.mddTicketingGetCardType(iArr, errorCode)) {
            result.setCode(TicketingCode.ERROR_GET_CARD_TYPE);
            result.setReaderCode(errorCode[0]);
            result.setMessage("Error Get Card Type");
            return false;
        }
        this.lastCard.setCardType(iArr[0]);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGetCardType", "SUCCESS", Intrinsics.stringPlus("Result GetCardType cardType: ", Integer.valueOf(iArr[0])));
        return true;
    }

    private final boolean findCard(String libFn, int timeout, TicketingResult result) {
        byte[] bArr = new byte[16];
        byte[] bArr2 = new byte[1];
        int[] iArr = {OrganicDriver.CARDTYPE_MIFARE};
        this.lib.getCallback().onProcessRunnning(libFn, "findCard", "Try Detect Card " + timeout + " ms");
        readerLib myReader = this.lib.getMyReader();
        Intrinsics.checkNotNull(myReader);
        if (!myReader.findCard(timeout, bArr, bArr2, iArr)) {
            result.setCode(TicketingCode.ERROR_CARD_NOT_FOUND);
            result.setReaderCode(65488);
            result.setMessage("Card Not Found");
            return false;
        }
        this.fCardType = iArr[0];
        Ticket emptyTicket = Ticket.INSTANCE.getEmptyTicket();
        this.lastCard = emptyTicket;
        String strByteArrayToHexString = utilsLib.ByteArrayToHexString(bArr);
        Intrinsics.checkNotNullExpressionValue(strByteArrayToHexString, "ByteArrayToHexString(uid)");
        emptyTicket.setCardUid(strByteArrayToHexString);
        this.lib.getCallback().onProcessRunnning(libFn, "findCard", "Success", "Result findCard uid:" + ByteString.of(bArr, 0, 16) + ", uidlen:" + ((int) bArr2[0]) + ", fCardType:" + this.fCardType + ", " + this.lastCard.getCardUid());
        result.setTicket(this.lastCard);
        return true;
    }

    private final void raiseAppTrxCounter(String libFn, int[] errorCode) throws Exception {
        long[] jArr = new long[1];
        long[] jArr2 = new long[1];
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingAppCounterGetInc", "Try mddTicketingAppCounterGetInc");
        mddMoneyLib mddLib = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingAppCounterGetInc", "isSuccessAppCounter " + mddLib.mddTicketingAppCounterGetInc(true, jArr2, errorCode) + ", " + jArr2[0]);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingAppCounterTrxInc", "Try mddTicketingAppCounterTrxInc");
        mddMoneyLib mddLib2 = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib2);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingAppCounterTrxInc", "isSuccessTrxCounter " + mddLib2.mddTicketingAppCounterTrxInc(true, jArr, errorCode) + ", " + jArr[0]);
    }

    private final boolean setCardType(String libFn, int cardType, int[] errorCode) throws Exception {
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingSetCardType", Intrinsics.stringPlus("Try Set Card Type ", Integer.valueOf(cardType)));
        mddMoneyLib mddLib = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib);
        boolean zMddTicketingSetCardType = mddLib.mddTicketingSetCardType(cardType, errorCode);
        if (!zMddTicketingSetCardType) {
            MifareTicketingCallback callback = this.lib.getCallback();
            String string = Integer.toString(errorCode[0], CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            callback.onProcessRunnning(libFn, "mddTicketingSetCardType", Intrinsics.stringPlus("ERROR 0x", string));
        }
        return zMddTicketingSetCardType;
    }

    private final boolean validateLastCardUID(Ticket lastCardFromApp, TicketingResult result) {
        if (!Intrinsics.areEqual(this.lastCard.getCardUid(), lastCardFromApp.getCardUid())) {
            result.setCode(TicketingCode.ERROR_INVALID_CARD);
            result.setReaderCode(5);
            result.setMessage("UID misMatch " + lastCardFromApp.getCardUid() + " vs " + this.lastCard.getCardUid());
            return false;
        }
        this.lastCard = lastCardFromApp;
        this.lastCardBeforeFunction = lastCardFromApp.copy((268435328 & 1) != 0 ? lastCardFromApp.cardUid : lastCardFromApp.getCardUid(), (268435328 & 2) != 0 ? lastCardFromApp.name : this.lastCard.getName(), (268435328 & 4) != 0 ? lastCardFromApp.cardExpirity : this.lastCard.getCardExpirity(), (268435328 & 8) != 0 ? lastCardFromApp.ticketExpirity : this.lastCard.getTicketExpirity(), (268435328 & 16) != 0 ? lastCardFromApp.deposit : this.lastCard.getDeposit(), (268435328 & 32) != 0 ? lastCardFromApp.minBalance : this.lastCard.getMinBalance(), (268435328 & 64) != 0 ? lastCardFromApp.listGate : this.lastCard.getListGate(), (268435328 & WorkQueueKt.BUFFER_CAPACITY) != 0 ? lastCardFromApp.regDb : null, (268435328 & Config.X_DENSITY) != 0 ? lastCardFromApp.version : 0, (268435328 & 512) != 0 ? lastCardFromApp.cardNumber : null, (268435328 & 1024) != 0 ? lastCardFromApp.balance : 0, (268435328 & 2048) != 0 ? lastCardFromApp.topupAmount : 0, (268435328 & ConstantsKt.DEFAULT_BLOCK_SIZE) != 0 ? lastCardFromApp.amount : 0, (268435328 & ConstantsKt.DEFAULT_BUFFER_SIZE) != 0 ? lastCardFromApp.point : 0, (268435328 & 16384) != 0 ? lastCardFromApp.report : null, (268435328 & 32768) != 0 ? lastCardFromApp.cardType : 0, (268435328 & 65536) != 0 ? lastCardFromApp.bankType : 0, (268435328 & 131072) != 0 ? lastCardFromApp.bankTypeStr : null, (268435328 & 262144) != 0 ? lastCardFromApp.bankTid : null, (268435328 & 524288) != 0 ? lastCardFromApp.bankMid : null, (268435328 & 1048576) != 0 ? lastCardFromApp.benefitMember : null, (268435328 & 2097152) != 0 ? lastCardFromApp.isMember : false, (268435328 & 4194304) != 0 ? lastCardFromApp.historyCard : null, (268435328 & 8388608) != 0 ? lastCardFromApp.listDataTicketRedeemed : null, (268435328 & 16777216) != 0 ? lastCardFromApp.terminal : null, (268435328 & 33554432) != 0 ? lastCardFromApp.trxReff : null, (268435328 & 67108864) != 0 ? lastCardFromApp.cashOutOnly : false, (268435328 & 134217728) != 0 ? lastCardFromApp.acak : 0L);
        return true;
    }

    @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0018\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "Lid/mdd/mifare_mdd_lib/model/TicketingResult;", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
    @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV3$getCardInfo$1", f = "MifareTicketingV3.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
    static final class C00681 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super TicketingResult>, Object> {
        final boolean $isCheckListHistory;
        final boolean $isCheckMin;
        final boolean $isCheckValidation;
        int label;

        C00681(boolean z, boolean z2, boolean z3, Continuation<? super C00681> continuation) {
            super(2, continuation);
            this.$isCheckValidation = z;
            this.$isCheckMin = z2;
            this.$isCheckListHistory = z3;
        }

        @Override
        public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
            return MifareTicketingV3.this.new C00681(this.$isCheckValidation, this.$isCheckMin, this.$isCheckListHistory, continuation);
        }

        @Override
        public final Object invoke(CoroutineScope coroutineScope, Continuation<? super TicketingResult> continuation) {
            return ((C00681) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
        }

        @Override
        public final Object invokeSuspend(Object obj) throws Throwable {
            IntrinsicsKt.getCOROUTINE_SUSPENDED();
            if (this.label != 0) {
                throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
            }
            ResultKt.throwOnFailure(obj);
            return MifareTicketingV3.getAllInfoTicket$default(MifareTicketingV3.this, this.$isCheckValidation, this.$isCheckMin, this.$isCheckListHistory, null, 8, null);
        }
    }

    public final void getCardInfo(boolean isSync, final boolean isCheckValidation, final boolean isCheckMin, final boolean isCheckListHistory) {
        if (isSync) {
            TicketingResult ticketingResult = (TicketingResult) BuildersKt__BuildersKt.runBlocking$default(null, new C00681(isCheckValidation, isCheckMin, isCheckListHistory, null), 1, null);
            this.lastResult = ticketingResult;
            if (ticketingResult.getCode() == TicketingCode.NO_ERROR) {
                this.lib.getCallback().onSuccessGetAllInfoTicket(this.lastResult.getTicket());
                return;
            } else {
                this.lib.getCallback().onErrorOperation(this.lastResult.getMessage(), String.valueOf(this.lastResult.getReaderCode()));
                return;
            }
        }
        if (this.getCardInfoJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV3.m376getCardInfo$lambda1(this.f$0, isCheckValidation, isCheckMin, isCheckListHistory);
            }
        });
    }

    public static final void m376getCardInfo$lambda1(MifareTicketingV3 mifareTicketingV3, boolean z, boolean z2, boolean z3) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "this$0");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV3$getCardInfo$2$1(mifareTicketingV3, z, z2, z3, null), 1, null);
    }

    static TicketingResult getAllInfoTicket$default(MifareTicketingV3 mifareTicketingV3, boolean z, boolean z2, boolean z3, String str, int i, Object obj) {
        if ((i & 8) != 0) {
            str = "";
        }
        return mifareTicketingV3.getAllInfoTicket(z, z2, z3, str);
    }

    private final TicketingResult getAllInfoTicket(boolean isCheckValidation, boolean isCheckMin, boolean isCheckListHistory, String uid) {
        String cardUid;
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_CARD_INFO);
        boolean z = true;
        int[] iArr = new int[1];
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        try {
            if (MTGlobalParam.INSTANCE.getMMediaType() != MDDMediaType.RFID) {
                this.lastCard.setCardUid(uid);
            } else {
                if (uid.length() != 0) {
                    z = false;
                }
                if (z) {
                    if (!findCard("getAllInfoTicket", this.fTimeOut, ticketingResult)) {
                        return ticketingResult;
                    }
                } else {
                    this.lastCard.setCardUid(uid);
                }
            }
            if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
                if (this.lastCard.getCardUid().length() > 8 && MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID) {
                    cardUid = this.lastCard.getCardUid().substring(0, 8);
                    Intrinsics.checkNotNullExpressionValue(cardUid, "this as java.lang.String…ing(startIndex, endIndex)");
                } else {
                    cardUid = this.lastCard.getCardUid();
                }
                ApiGeneralResponse<Ticket> apiGeneralResponseCardInfo = this.lib.getApiUtils().cardInfo(new CardInfoRequest(cardUid, 0L, 2, null));
                if (apiGeneralResponseCardInfo.getResponse().getCode() == 200) {
                    this.lastCard = apiGeneralResponseCardInfo.getData();
                    if (!checkHostValidation$default(this, "getAllInfoTicket", false, false, isCheckListHistory, false, false, ticketingResult, 32, null)) {
                        return ticketingResult;
                    }
                    ticketingResult.setMessage(apiGeneralResponseCardInfo.getResponse().getMessage());
                    ticketingResult.setTicket(apiGeneralResponseCardInfo.getData());
                } else {
                    ticketingResult.setReaderCode(apiGeneralResponseCardInfo.getResponse().getCode());
                    ticketingResult.setMessage(String.valueOf(apiGeneralResponseCardInfo.getDetails()));
                    return ticketingResult;
                }
            } else if (!getCardType("getAllInfoTicket", iArr, ticketingResult) || !getCardInfoNative("getAllInfoTicket", iArr, ticketingResult) || !getRegDB("getAllInfoTicket", iArr, ticketingResult) || !checkHostValidation$default(this, "getAllInfoTicket", isCheckValidation, isCheckMin, isCheckListHistory, false, false, ticketingResult, 32, null) || !getTicketListAndQty("getAllInfoTicket", iArr, ticketingResult)) {
                return ticketingResult;
            }
            ticketingResult.setCode(TicketingCode.NO_ERROR);
            readerLib myReader = this.lib.getMyReader();
            Intrinsics.checkNotNull(myReader);
            myReader.beep();
            return ticketingResult;
        } catch (Exception e) {
            e.printStackTrace();
            ticketingResult.setCode(TicketingCode.ERROR_CARD_INFO);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed Get Card Info readerCode: ");
            String string = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }

    public final void postPersoCardPOS(final Ticket lastCardFromApp) {
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        if (this.postPersoCardPOSJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV3.m379postPersoCardPOS$lambda2(this.f$0, lastCardFromApp);
            }
        });
    }

    public static final void m379postPersoCardPOS$lambda2(MifareTicketingV3 mifareTicketingV3, Ticket ticket) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "this$0");
        Intrinsics.checkNotNullParameter(ticket, "$lastCardFromApp");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV3$postPersoCardPOS$1$1(mifareTicketingV3, ticket, null), 1, null);
    }

    public final TicketingResult postPersoCardPOSTask(Ticket lastCardFromApp) {
        char c;
        Object[] version;
        boolean cardType;
        String cardUid;
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_POST_PERSO);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            if (MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID && !findCard("postPersoCardPOSTask", this.fTimeOut, ticketingResult)) {
                return ticketingResult;
            }
            if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
                if (this.lastCard.getCardUid().length() > 8 && MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID) {
                    cardUid = this.lastCard.getCardUid().substring(0, 8);
                    Intrinsics.checkNotNullExpressionValue(cardUid, "this as java.lang.String…ing(startIndex, endIndex)");
                } else {
                    cardUid = this.lastCard.getCardUid();
                }
                lastCardFromApp.setCardUid(cardUid);
                lastCardFromApp.setTerminal(MTGlobalParam.INSTANCE.getMTerminaId());
                ApiGeneralResponse<Ticket> apiGeneralResponsePostPerso = this.lib.getApiUtils().postPerso(lastCardFromApp);
                if (apiGeneralResponsePostPerso.getResponse().getCode() == 200) {
                    this.lastCard = apiGeneralResponsePostPerso.getData();
                    ticketingResult.setMessage(apiGeneralResponsePostPerso.getResponse().getMessage());
                    ticketingResult.setTicket(apiGeneralResponsePostPerso.getData());
                    ticketingResult.setCode(TicketingCode.NO_ERROR);
                    readerLib myReader = this.lib.getMyReader();
                    if (myReader != null) {
                        myReader.beep();
                    }
                } else {
                    ticketingResult.setReaderCode(apiGeneralResponsePostPerso.getResponse().getCode());
                    ticketingResult.setMessage(String.valueOf(apiGeneralResponsePostPerso.getDetails()));
                }
                return ticketingResult;
            }
            if (!validateLastCardUID(lastCardFromApp, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 2) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.getTicket().setCardExpirity(this.lastCard.getCardExpirity());
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong card type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            c = 0;
            try {
                if (!checkHostValidation$default(this, "postPersoCardPOSTask", true, false, false, true, false, ticketingResult, 32, null)) {
                    return ticketingResult;
                }
                this.lib.getCallback().onProcessRunnning("postPersoCardPOSTask", "mddTicketingSetPerso", Intrinsics.stringPlus("lastCardBeforePerso = ", this.lastCardBeforeFunction), "Try TicketingSetPerso");
                mddMoneyLib mddLib = this.lib.getMddLib();
                Intrinsics.checkNotNull(mddLib);
                String name = lastCardFromApp.getName();
                byte[] bArrHexStringToByteArray = utilsLib.HexStringToByteArray(lastCardFromApp.getRegDb());
                int i = this.cSessionId;
                int i2 = this.hostCardExpirity;
                version = lastCardFromApp.getVersion();
                try {
                    if (!mddLib.mddTicketingSetPerso(name, bArrHexStringToByteArray, i, i2, version, lastCardFromApp.getDeposit(), lastCardFromApp.getMinBalance(), iArr)) {
                        ticketingResult.setCode(TicketingCode.ERROR_POST_PERSO);
                        ticketingResult.setReaderCode(iArr[0]);
                        String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                        Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                        ticketingResult.setMessage(Intrinsics.stringPlus("Set Perso Error 0x", string));
                        return ticketingResult;
                    }
                    this.lastCard.setName(lastCardFromApp.getName());
                    this.lastCard.setRegDb(lastCardFromApp.getRegDb());
                    this.lastCard.setVersion(lastCardFromApp.getVersion());
                    this.lastCard.setDeposit(lastCardFromApp.getDeposit());
                    this.lastCard.setMinBalance(lastCardFromApp.getMinBalance());
                    this.lastCard.setCardExpirity(String.valueOf(this.hostCardExpirity));
                    int i3 = 3;
                    do {
                        cardType = setCardType("postPersoCardPOSTask", 3, iArr);
                        i3--;
                        if (i3 <= 0) {
                            break;
                        }
                    } while (!cardType);
                    if (!cardType) {
                        ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                        ticketingResult.setReaderCode(iArr[0]);
                        String string2 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                        Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                        ticketingResult.setMessage(Intrinsics.stringPlus("Set Card Type Error 0x", string2));
                        return ticketingResult;
                    }
                    this.lastCard.setCardType(3);
                    String[] strArr = new String[1];
                    int[] iArr2 = {this.lastCard.getBalance()};
                    if (lastCardFromApp.getTopupAmount() > 0) {
                        mddMoneyLib mddLib2 = this.lib.getMddLib();
                        Intrinsics.checkNotNull(mddLib2);
                        if (!mddLib2.mddTicketingCardResetBalance(iArr)) {
                            MifareTicketingCallback callback = this.lib.getCallback();
                            StringBuilder sbAppend = new StringBuilder().append("LastBalance ").append(iArr2[0]).append(", Try again (");
                            String string3 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                            Intrinsics.checkNotNullExpressionValue(string3, "toString(this, checkRadix(radix))");
                            callback.onProcessRunnning("postPersoCardPOSTask", "mddTicketingCardResetBalance", "Failed", sbAppend.append(string3).append(')').toString());
                            mddMoneyLib mddLib3 = this.lib.getMddLib();
                            Intrinsics.checkNotNull(mddLib3);
                            mddLib3.mddTicketingCardResetBalance(iArr);
                        }
                        MifareTicketingCallback callback2 = this.lib.getCallback();
                        StringBuilder sbAppend2 = new StringBuilder().append("Waive process (");
                        String string4 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                        Intrinsics.checkNotNullExpressionValue(string4, "toString(this, checkRadix(radix))");
                        callback2.onProcessRunnning("postPersoCardPOSTask", "mddTicketingCardResetBalance", "Success", sbAppend2.append(string4).append(')').toString());
                        mddMoneyLib mddLib4 = this.lib.getMddLib();
                        Intrinsics.checkNotNull(mddLib4);
                        if (!mddLib4.mddTicketingBalanceTopupJNI(this.cSessionId, lastCardFromApp.getTopupAmount(), iArr2, strArr, iArr)) {
                            ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
                            ticketingResult.setReaderCode(iArr[0]);
                            String string5 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
                            Intrinsics.checkNotNullExpressionValue(string5, "toString(this, checkRadix(radix))");
                            ticketingResult.setMessage(Intrinsics.stringPlus("Reset Balance Error ", string5));
                            return ticketingResult;
                        }
                        this.lib.getCallback().onProcessRunnning("postPersoCardPOSTask", "mddTicketingBalanceTopupJNI", "Success", "LastBalance " + iArr2[0] + ", Report: " + ((Object) strArr[0]));
                        this.lastCard.setBalance(iArr2[0]);
                        this.lastCard.setReport(String.valueOf(strArr[0]));
                    }
                    ticketingResult.setTicket(this.lastCard);
                    ticketingResult.setCode(TicketingCode.NO_ERROR);
                    readerLib myReader2 = this.lib.getMyReader();
                    if (myReader2 != null) {
                        myReader2.beep();
                    }
                    return ticketingResult;
                } catch (Exception e) {
                    e = e;
                }
            } catch (Exception e2) {
                e = e2;
                version = iArr;
            }
            e.printStackTrace();
            ticketingResult.setCode(TicketingCode.ERROR_POST_PERSO);
            ticketingResult.setReaderCode(version[c]);
            StringBuilder sb = new StringBuilder("Failed postPersoCardPOS readerCode: ");
            String string6 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string6, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string6).append(", Ex: ").append(e).toString());
            return ticketingResult;
        } catch (Exception e3) {
            e = e3;
            c = 0;
            version = iArr;
        }
    }

    public static void topupTicket$default(MifareTicketingV3 mifareTicketingV3, Ticket ticket, boolean z, int i, Object obj) {
        if ((i & 2) != 0) {
            z = false;
        }
        mifareTicketingV3.topupTicket(ticket, z);
    }

    public final void topupTicket(final Ticket lastCardFromApp, final boolean isMulti) {
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        if (this.topupTicketJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV3.m386topupTicket$lambda3(this.f$0, lastCardFromApp, isMulti);
            }
        });
    }

    public static final void m386topupTicket$lambda3(MifareTicketingV3 mifareTicketingV3, Ticket ticket, boolean z) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "this$0");
        Intrinsics.checkNotNullParameter(ticket, "$lastCardFromApp");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV3$topupTicket$1$1(mifareTicketingV3, ticket, z, null), 1, null);
    }

    public static Object topupTicketTask$default(MifareTicketingV3 mifareTicketingV3, Ticket ticket, boolean z, Continuation continuation, int i, Object obj) {
        if ((i & 2) != 0) {
            z = false;
        }
        return mifareTicketingV3.topupTicketTask(ticket, z, continuation);
    }

    public final Object topupTicketTask(Ticket ticket, boolean z, Continuation<? super TicketingResult> continuation) throws Throwable {
        C00701 c00701;
        int[] iArr;
        TicketingResult ticketingResult;
        char c;
        TicketingResult ticketingResult2;
        int[] iArr2;
        int i;
        String str;
        TicketingResult ticketingResult3;
        boolean z2;
        MifareTicketingV3 mifareTicketingV3;
        String str2;
        MifareTicketingV3 mifareTicketingV4;
        String cardUid;
        boolean z3;
        int kodeGate;
        int quantity;
        mddMoneyLib mddLib;
        readerLib myReader;
        ArrayList arrayList;
        Iterator<T> it2;
        ArrayList arrayList2;
        ArrayList arrayList3;
        Iterator<T> it3;
        mddMoneyLib mddLib2;
        if (continuation instanceof C00701) {
            c00701 = (C00701) continuation;
            if ((c00701.label & Integer.MIN_VALUE) != 0) {
                c00701.label -= Integer.MIN_VALUE;
            } else {
                c00701 = new C00701(continuation);
            }
        } else {
            c00701 = new C00701(continuation);
        }
        C00701 c00702 = c00701;
        Object obj = c00702.result;
        Object coroutine_suspended = IntrinsicsKt.getCOROUTINE_SUSPENDED();
        int i2 = c00702.label;
        if (i2 == 0) {
            ResultKt.throwOnFailure(obj);
            TicketingResult ticketingResult4 = new TicketingResult(null, 0, null, null, 15, null);
            ticketingResult4.setCode(TicketingCode.ERROR_TOPUP_TICKET);
            this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
            int[] iArr3 = new int[1];
            try {
                if (MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID) {
                    try {
                        if (!findCard("topupTicketTask", getFTimeOut(), ticketingResult4)) {
                            return ticketingResult4;
                        }
                    } catch (Exception e) {
                        e = e;
                        iArr2 = iArr3;
                        ticketingResult2 = ticketingResult4;
                        c = 0;
                        e.printStackTrace();
                        ticketingResult2.setCode(TicketingCode.ERROR_TOPUP_TICKET);
                        ticketingResult2.setReaderCode(iArr2[c]);
                        StringBuilder sb = new StringBuilder("Failed topupTicket readerCode: ");
                        String string = Integer.toString(ticketingResult2.getReaderCode(), CharsKt.checkRadix(16));
                        Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                        ticketingResult2.setMessage(sb.append(string).append(", Ex: ").append(e).toString());
                        return ticketingResult2;
                    }
                }
                if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
                    if (getLastCard().getCardUid().length() > 8 && MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID) {
                        cardUid = getLastCard().getCardUid().substring(0, 8);
                        Intrinsics.checkNotNullExpressionValue(cardUid, "this as java.lang.String…ing(startIndex, endIndex)");
                    } else {
                        cardUid = getLastCard().getCardUid();
                    }
                    ticket.setCardUid(cardUid);
                    ticket.setTerminal(MTGlobalParam.INSTANCE.getMTerminaId());
                    ApiGeneralResponse<Ticket> apiGeneralResponse = this.lib.getApiUtils().topUpTickets(ticket);
                    if (apiGeneralResponse.getResponse().getCode() == 200) {
                        setLastCard(apiGeneralResponse.getData());
                        ticketingResult4.setMessage(apiGeneralResponse.getResponse().getMessage());
                        ticketingResult4.setTicket(apiGeneralResponse.getData());
                        ticketingResult4.setCode(TicketingCode.NO_ERROR);
                        readerLib myReader2 = this.lib.getMyReader();
                        if (myReader2 != null) {
                            myReader2.beep();
                        }
                    } else {
                        ticketingResult4.setReaderCode(apiGeneralResponse.getResponse().getCode());
                        ticketingResult4.setMessage(String.valueOf(apiGeneralResponse.getDetails()));
                    }
                    return ticketingResult4;
                }
                if (!validateLastCardUID(ticket, ticketingResult4)) {
                    return ticketingResult4;
                }
                if (getLastCard().getCardType() != 3 && getLastCard().getCardType() != 4) {
                    ticketingResult4.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                    ticketingResult4.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                    ticketingResult4.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Boxing.boxInt(getLastCard().getCardType())));
                    return ticketingResult4;
                }
                if (Integer.parseInt(getLastCard().getCardExpirity()) < this.cSessionId) {
                    ticketingResult4.setCode(TicketingCode.ERROR_CARD_EXPIRED);
                    ticketingResult4.setReaderCode(4111);
                    ticketingResult4.setMessage("Kartu Expired");
                    return ticketingResult4;
                }
                iArr = iArr3;
                c = 0;
                i = 1;
                try {
                    if (!checkHostValidation("topupTicketTask", true, false, false, false, true, ticketingResult4)) {
                        return ticketingResult4;
                    }
                    ticketingResult = ticketingResult4;
                    try {
                        if (Integer.parseInt(getLastCard().getTicketExpirity()) < this.cSessionId) {
                            this.lib.getCallback().onProcessRunnning("topupTicketTask", "", Intrinsics.stringPlus("Ticket Expired ", getLastCard().getTicketExpirity()));
                            mddMoneyLib mddLib3 = this.lib.getMddLib();
                            Intrinsics.checkNotNull(mddLib3);
                            mddLib3.mddTicketingGetClear(iArr);
                            c00702.L$0 = this;
                            c00702.L$1 = "topupTicketTask";
                            c00702.L$2 = ticketingResult;
                            c00702.L$3 = iArr;
                            c00702.Z$0 = z;
                            c00702.label = 1;
                            if (DelayKt.delay(2000L, c00702) == coroutine_suspended) {
                                return coroutine_suspended;
                            }
                            str2 = "topupTicketTask";
                            ticketingResult2 = ticketingResult;
                            z2 = z;
                            mifareTicketingV4 = this;
                            iArr2 = iArr;
                            iArr = iArr2;
                            ticketingResult3 = ticketingResult2;
                            str = str2;
                            mifareTicketingV3 = mifareTicketingV4;
                        } else {
                            str = "topupTicketTask";
                            ticketingResult3 = ticketingResult;
                            z2 = z;
                            mifareTicketingV3 = this;
                        }
                        MifareTicketingCallback callback = mifareTicketingV3.lib.getCallback();
                        String[] strArr = new String[i];
                        if (z2) {
                            z3 = i;
                        } else {
                            z3 = c;
                        }
                        strArr[c] = Intrinsics.stringPlus("isMulti ", Boxing.boxBoolean(z3));
                        callback.onProcessRunnning(str, "", strArr);
                        if (z2) {
                            List<Gate> listGate = mifareTicketingV3.getLastCard().getListGate();
                            arrayList = new ArrayList(CollectionsKt.collectionSizeOrDefault(listGate, 10));
                            it2 = listGate.iterator();
                            while (it2.hasNext()) {
                                arrayList.add(Boxing.boxInt(((Gate) it2.next()).getKodeGate()));
                            }
                            arrayList2 = arrayList;
                            List<Gate> listGate2 = mifareTicketingV3.getLastCard().getListGate();
                            arrayList3 = new ArrayList(CollectionsKt.collectionSizeOrDefault(listGate2, 10));
                            it3 = listGate2.iterator();
                            while (it3.hasNext()) {
                                arrayList3.add(Boxing.boxInt(((Gate) it3.next()).getQuantity()));
                            }
                            MifareTicketingCallback callback2 = mifareTicketingV3.lib.getCallback();
                            String[] strArr2 = new String[i];
                            strArr2[c] = Intrinsics.stringPlus("Try TopUp Multi -> ", mifareTicketingV3.getLastCard().getListGate());
                            callback2.onProcessRunnning(str, "mddTicketingGateTopups", strArr2);
                            mddLib2 = mifareTicketingV3.lib.getMddLib();
                            Intrinsics.checkNotNull(mddLib2);
                            if (!mddLib2.mddTicketingGateTopups(CollectionsKt.toIntArray(arrayList2), CollectionsKt.toIntArray(arrayList3), mifareTicketingV3.cSessionId, mifareTicketingV3.hostCardExtendExpirity, 1, iArr)) {
                                ticketingResult3.setCode(TicketingCode.ERROR_TOPUP_TICKET);
                                ticketingResult3.setReaderCode(iArr[c]);
                                String string2 = Integer.toString(iArr[c], CharsKt.checkRadix(16));
                                Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                                ticketingResult3.setMessage(Intrinsics.stringPlus("Error MultiTopUp Ticket errorCode: ", string2));
                                return ticketingResult3;
                            }
                        } else {
                            for (Gate gate : mifareTicketingV3.getLastCard().getListGate()) {
                                kodeGate = gate.getKodeGate();
                                quantity = gate.getQuantity();
                                MifareTicketingCallback callback3 = mifareTicketingV3.lib.getCallback();
                                String[] strArr3 = new String[i];
                                strArr3[c] = "Try TopUp -> kodeGate " + kodeGate + ", quantity " + quantity;
                                callback3.onProcessRunnning(str, "mddTicketingGateTopup", strArr3);
                                mddLib = mifareTicketingV3.lib.getMddLib();
                                Intrinsics.checkNotNull(mddLib);
                                if (!mddLib.mddTicketingGateTopup(kodeGate, quantity, mifareTicketingV3.cSessionId, mifareTicketingV3.hostCardExtendExpirity, 1, iArr)) {
                                    ticketingResult3.setCode(TicketingCode.ERROR_TOPUP_TICKET);
                                    ticketingResult3.setReaderCode(iArr[c]);
                                    StringBuilder sbAppend = new StringBuilder().append("Error TopUp kodeGate: ").append(kodeGate).append(", quantity: ").append(quantity).append(", errorCode: ");
                                    String string3 = Integer.toString(iArr[c], CharsKt.checkRadix(16));
                                    Intrinsics.checkNotNullExpressionValue(string3, "toString(this, checkRadix(radix))");
                                    ticketingResult3.setMessage(sbAppend.append(string3).toString());
                                    return ticketingResult3;
                                }
                                i = 1;
                            }
                        }
                        if (mifareTicketingV3.setCardType(str, 4, iArr)) {
                            mifareTicketingV3.raiseAppTrxCounter(str, iArr);
                        }
                        ticketingResult3.setCode(TicketingCode.NO_ERROR);
                        myReader = mifareTicketingV3.lib.getMyReader();
                        if (myReader == null) {
                            myReader.beep();
                        }
                        return ticketingResult3;
                    } catch (Exception e2) {
                        e = e2;
                        ticketingResult2 = ticketingResult;
                    }
                } catch (Exception e3) {
                    e = e3;
                    ticketingResult = ticketingResult4;
                }
            } catch (Exception e4) {
                e = e4;
                iArr = iArr3;
                ticketingResult = ticketingResult4;
                c = 0;
            }
            ticketingResult2 = ticketingResult;
        } else if (i2 == 1) {
            z2 = c00702.Z$0;
            iArr2 = (int[]) c00702.L$3;
            ticketingResult2 = (TicketingResult) c00702.L$2;
            str2 = (String) c00702.L$1;
            mifareTicketingV4 = (MifareTicketingV3) c00702.L$0;
            try {
                ResultKt.throwOnFailure(obj);
                c = 0;
                i = 1;
                iArr = iArr2;
                ticketingResult3 = ticketingResult2;
                str = str2;
                mifareTicketingV3 = mifareTicketingV4;
                try {
                    MifareTicketingCallback callback4 = mifareTicketingV3.lib.getCallback();
                    String[] strArr4 = new String[i];
                    if (z2) {
                        z3 = i;
                    } else {
                        z3 = c;
                    }
                    strArr4[c] = Intrinsics.stringPlus("isMulti ", Boxing.boxBoolean(z3));
                    callback4.onProcessRunnning(str, "", strArr4);
                    if (z2) {
                        List<Gate> listGate3 = mifareTicketingV3.getLastCard().getListGate();
                        arrayList = new ArrayList(CollectionsKt.collectionSizeOrDefault(listGate3, 10));
                        it2 = listGate3.iterator();
                        while (it2.hasNext()) {
                            arrayList.add(Boxing.boxInt(((Gate) it2.next()).getKodeGate()));
                        }
                        arrayList2 = arrayList;
                        List<Gate> listGate4 = mifareTicketingV3.getLastCard().getListGate();
                        arrayList3 = new ArrayList(CollectionsKt.collectionSizeOrDefault(listGate4, 10));
                        it3 = listGate4.iterator();
                        while (it3.hasNext()) {
                            arrayList3.add(Boxing.boxInt(((Gate) it3.next()).getQuantity()));
                        }
                        MifareTicketingCallback callback5 = mifareTicketingV3.lib.getCallback();
                        String[] strArr5 = new String[i];
                        strArr5[c] = Intrinsics.stringPlus("Try TopUp Multi -> ", mifareTicketingV3.getLastCard().getListGate());
                        callback5.onProcessRunnning(str, "mddTicketingGateTopups", strArr5);
                        mddLib2 = mifareTicketingV3.lib.getMddLib();
                        Intrinsics.checkNotNull(mddLib2);
                        if (!mddLib2.mddTicketingGateTopups(CollectionsKt.toIntArray(arrayList2), CollectionsKt.toIntArray(arrayList3), mifareTicketingV3.cSessionId, mifareTicketingV3.hostCardExtendExpirity, 1, iArr)) {
                            ticketingResult3.setCode(TicketingCode.ERROR_TOPUP_TICKET);
                            ticketingResult3.setReaderCode(iArr[c]);
                            String string4 = Integer.toString(iArr[c], CharsKt.checkRadix(16));
                            Intrinsics.checkNotNullExpressionValue(string4, "toString(this, checkRadix(radix))");
                            ticketingResult3.setMessage(Intrinsics.stringPlus("Error MultiTopUp Ticket errorCode: ", string4));
                            return ticketingResult3;
                        }
                    } else {
                        while (r0.hasNext()) {
                            kodeGate = gate.getKodeGate();
                            quantity = gate.getQuantity();
                            MifareTicketingCallback callback6 = mifareTicketingV3.lib.getCallback();
                            String[] strArr6 = new String[i];
                            strArr6[c] = "Try TopUp -> kodeGate " + kodeGate + ", quantity " + quantity;
                            callback6.onProcessRunnning(str, "mddTicketingGateTopup", strArr6);
                            mddLib = mifareTicketingV3.lib.getMddLib();
                            Intrinsics.checkNotNull(mddLib);
                            if (!mddLib.mddTicketingGateTopup(kodeGate, quantity, mifareTicketingV3.cSessionId, mifareTicketingV3.hostCardExtendExpirity, 1, iArr)) {
                                ticketingResult3.setCode(TicketingCode.ERROR_TOPUP_TICKET);
                                ticketingResult3.setReaderCode(iArr[c]);
                                StringBuilder sbAppend2 = new StringBuilder().append("Error TopUp kodeGate: ").append(kodeGate).append(", quantity: ").append(quantity).append(", errorCode: ");
                                String string5 = Integer.toString(iArr[c], CharsKt.checkRadix(16));
                                Intrinsics.checkNotNullExpressionValue(string5, "toString(this, checkRadix(radix))");
                                ticketingResult3.setMessage(sbAppend2.append(string5).toString());
                                return ticketingResult3;
                            }
                            i = 1;
                        }
                    }
                    if (mifareTicketingV3.setCardType(str, 4, iArr)) {
                        mifareTicketingV3.raiseAppTrxCounter(str, iArr);
                    }
                    ticketingResult3.setCode(TicketingCode.NO_ERROR);
                    myReader = mifareTicketingV3.lib.getMyReader();
                    if (myReader == null) {
                        myReader.beep();
                    }
                    return ticketingResult3;
                } catch (Exception e5) {
                    e = e5;
                    ticketingResult2 = ticketingResult3;
                }
            } catch (Exception e6) {
                e = e6;
                c = 0;
                e.printStackTrace();
                ticketingResult2.setCode(TicketingCode.ERROR_TOPUP_TICKET);
                ticketingResult2.setReaderCode(iArr2[c]);
                StringBuilder sb2 = new StringBuilder("Failed topupTicket readerCode: ");
                String string6 = Integer.toString(ticketingResult2.getReaderCode(), CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string6, "toString(this, checkRadix(radix))");
                ticketingResult2.setMessage(sb2.append(string6).append(", Ex: ").append(e).toString());
                return ticketingResult2;
            }
        } else {
            throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
        }
        iArr2 = iArr;
        e.printStackTrace();
        ticketingResult2.setCode(TicketingCode.ERROR_TOPUP_TICKET);
        ticketingResult2.setReaderCode(iArr2[c]);
        StringBuilder sb3 = new StringBuilder("Failed topupTicket readerCode: ");
        String string7 = Integer.toString(ticketingResult2.getReaderCode(), CharsKt.checkRadix(16));
        Intrinsics.checkNotNullExpressionValue(string7, "toString(this, checkRadix(radix))");
        ticketingResult2.setMessage(sb3.append(string7).append(", Ex: ").append(e).toString());
        return ticketingResult2;
    }

    public final void topupBalanceCard(final Ticket lastCardFromApp, final int topUpAmount) {
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        if (this.topupBalanceCardJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV3.m385topupBalanceCard$lambda6(this.f$0, lastCardFromApp, topUpAmount);
            }
        });
    }

    public static final void m385topupBalanceCard$lambda6(MifareTicketingV3 mifareTicketingV3, Ticket ticket, int i) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "this$0");
        Intrinsics.checkNotNullParameter(ticket, "$lastCardFromApp");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV3$topupBalanceCard$1$1(mifareTicketingV3, ticket, i, null), 1, null);
    }

    public final void voidBalanceCard(final Ticket lastCardFromApp, final int topUpAmount) {
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        if (this.topupBalanceCardJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV3.m387voidBalanceCard$lambda7(this.f$0, lastCardFromApp, topUpAmount);
            }
        });
    }

    public static final void m387voidBalanceCard$lambda7(MifareTicketingV3 mifareTicketingV3, Ticket ticket, int i) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "this$0");
        Intrinsics.checkNotNullParameter(ticket, "$lastCardFromApp");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV3$voidBalanceCard$1$1(mifareTicketingV3, ticket, i, null), 1, null);
    }

    public final TicketingResult topupBalanceCardTask(Ticket lastCardFromApp, int amount) {
        char c;
        String cardUid;
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            if (MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID && !findCard("topupBalanceCardTask", this.fTimeOut, ticketingResult)) {
                return ticketingResult;
            }
            if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
                if (this.lastCard.getCardUid().length() > 8 && MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID) {
                    cardUid = this.lastCard.getCardUid().substring(0, 8);
                    Intrinsics.checkNotNullExpressionValue(cardUid, "this as java.lang.String…ing(startIndex, endIndex)");
                } else {
                    cardUid = this.lastCard.getCardUid();
                }
                lastCardFromApp.setCardUid(cardUid);
                lastCardFromApp.setTopupAmount(amount);
                lastCardFromApp.setTerminal(MTGlobalParam.INSTANCE.getMTerminaId());
                ApiGeneralResponse<Ticket> apiGeneralResponse = this.lib.getApiUtils().topUpBalance(lastCardFromApp);
                if (apiGeneralResponse.getResponse().getCode() == 200) {
                    this.lastCard = apiGeneralResponse.getData();
                    ticketingResult.setMessage(apiGeneralResponse.getResponse().getMessage());
                    ticketingResult.setTicket(apiGeneralResponse.getData());
                    ticketingResult.setCode(TicketingCode.NO_ERROR);
                    readerLib myReader = this.lib.getMyReader();
                    if (myReader != null) {
                        myReader.beep();
                    }
                } else {
                    ticketingResult.setReaderCode(apiGeneralResponse.getResponse().getCode());
                    ticketingResult.setMessage(String.valueOf(apiGeneralResponse.getDetails()));
                }
                return ticketingResult;
            }
            if (!validateLastCardUID(lastCardFromApp, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            if (Integer.parseInt(this.lastCard.getCardExpirity()) < this.cSessionId) {
                ticketingResult.setCode(TicketingCode.ERROR_CARD_EXPIRED);
                ticketingResult.setReaderCode(4111);
                ticketingResult.setMessage("Kartu Expired");
                return ticketingResult;
            }
            int[] iArr2 = new int[1];
            String[] strArr = new String[1];
            this.lib.getCallback().onProcessRunnning("topupBalanceCardTask", "mddTicketingBalanceTopupJNI", Intrinsics.stringPlus("Try topupBalance ", Integer.valueOf(amount)));
            mddMoneyLib mddLib = this.lib.getMddLib();
            Intrinsics.checkNotNull(mddLib);
            c = 0;
            try {
                if (!mddLib.mddTicketingBalanceTopupJNI(this.cSessionId, amount, iArr2, strArr, iArr)) {
                    ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
                    ticketingResult.setReaderCode(iArr[0]);
                    String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                    ticketingResult.setMessage(Intrinsics.stringPlus("Error Topup Balance 0x", string));
                    return ticketingResult;
                }
                this.lib.getCallback().onProcessRunnning("topupBalanceCardTask", "mddTicketingBalanceTopupJNI", "Success", "LastBalance " + iArr2[0] + ", Report: " + ((Object) strArr[0]));
                int balance = this.lastCard.getBalance() + amount;
                int i = iArr2[0];
                if (balance != i) {
                    ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
                    ticketingResult.setReaderCode(iArr[0]);
                    ticketingResult.setMessage("Result Balance Mismatch, lastcard.balance " + balance + " vs " + iArr2[0]);
                    return ticketingResult;
                }
                this.lastCard.setBalance(i);
                this.lastCard.setReport(String.valueOf(strArr[0]));
                ticketingResult.setTicket(this.lastCard);
                raiseAppTrxCounter("topupBalanceCardTask", iArr);
                ticketingResult.setCode(TicketingCode.NO_ERROR);
                readerLib myReader2 = this.lib.getMyReader();
                if (myReader2 != null) {
                    myReader2.beep();
                }
                return ticketingResult;
            } catch (Exception e) {
                e = e;
                e.printStackTrace();
                ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
                ticketingResult.setReaderCode(iArr[c]);
                StringBuilder sb = new StringBuilder("Failed topupBalance readerCode: ");
                String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                ticketingResult.setMessage(sb.append(string2).append(", Ex: ").append(e).toString());
                return ticketingResult;
            }
        } catch (Exception e2) {
            e = e2;
            c = 0;
        }
    }

    public final TicketingResult voidBalanceCardTask(Ticket lastCardFromApp, int amount) {
        char c;
        String cardUid;
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_VOID_BALANCE);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            this.lib.getCallback().onProcessRunnning("voidBalanceCardTask", "mddTicketingBalanceTopupJNI", Intrinsics.stringPlus("Try voidBalance ", Integer.valueOf(amount)));
            if (MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID && !findCard("voidBalanceCardTask", this.fTimeOut, ticketingResult)) {
                return ticketingResult;
            }
            if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
                if (this.lastCard.getCardUid().length() > 8 && MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID) {
                    cardUid = this.lastCard.getCardUid().substring(0, 8);
                    Intrinsics.checkNotNullExpressionValue(cardUid, "this as java.lang.String…ing(startIndex, endIndex)");
                } else {
                    cardUid = this.lastCard.getCardUid();
                }
                lastCardFromApp.setCardUid(cardUid);
                lastCardFromApp.setTopupAmount(amount);
                lastCardFromApp.setTerminal(MTGlobalParam.INSTANCE.getMTerminaId());
                ApiGeneralResponse<Ticket> apiGeneralResponseVoidBalance = this.lib.getApiUtils().voidBalance(lastCardFromApp);
                if (apiGeneralResponseVoidBalance.getResponse().getCode() == 200) {
                    this.lastCard = apiGeneralResponseVoidBalance.getData();
                    ticketingResult.setMessage(apiGeneralResponseVoidBalance.getResponse().getMessage());
                    ticketingResult.setTicket(apiGeneralResponseVoidBalance.getData());
                    ticketingResult.setCode(TicketingCode.NO_ERROR);
                    readerLib myReader = this.lib.getMyReader();
                    if (myReader != null) {
                        myReader.beep();
                    }
                } else {
                    ticketingResult.setReaderCode(apiGeneralResponseVoidBalance.getResponse().getCode());
                    ticketingResult.setMessage(String.valueOf(apiGeneralResponseVoidBalance.getDetails()));
                }
                return ticketingResult;
            }
            if (!validateLastCardUID(lastCardFromApp, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            if (Integer.parseInt(this.lastCard.getCardExpirity()) < this.cSessionId) {
                ticketingResult.setCode(TicketingCode.ERROR_CARD_EXPIRED);
                ticketingResult.setReaderCode(4111);
                ticketingResult.setMessage("Kartu Expired");
                return ticketingResult;
            }
            int[] iArr2 = new int[1];
            String[] strArr = new String[1];
            mddMoneyLib mddLib = this.lib.getMddLib();
            Intrinsics.checkNotNull(mddLib);
            c = 0;
            try {
                if (!mddLib.mddTicketingBalanceTopupJNI(this.cSessionId, amount, iArr2, strArr, iArr)) {
                    ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
                    ticketingResult.setReaderCode(iArr[0]);
                    String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                    ticketingResult.setMessage(Intrinsics.stringPlus("Error Topup Balance 0x", string));
                    return ticketingResult;
                }
                this.lib.getCallback().onProcessRunnning("voidBalanceCardTask", "mddTicketingBalanceTopupJNI", "Success", "LastBalance " + iArr2[0] + ", Report: " + ((Object) strArr[0]));
                int balance = this.lastCard.getBalance() + amount;
                int i = iArr2[0];
                if (balance != i) {
                    ticketingResult.setCode(TicketingCode.ERROR_VOID_BALANCE);
                    ticketingResult.setReaderCode(iArr[0]);
                    ticketingResult.setMessage("Result Balance Mismatch, lastcard.balance " + balance + " vs " + iArr2[0]);
                    return ticketingResult;
                }
                this.lastCard.setBalance(i);
                this.lastCard.setReport(String.valueOf(strArr[0]));
                ticketingResult.setTicket(this.lastCard);
                raiseAppTrxCounter("voidBalanceCardTask", iArr);
                ticketingResult.setCode(TicketingCode.NO_ERROR);
                readerLib myReader2 = this.lib.getMyReader();
                if (myReader2 != null) {
                    myReader2.beep();
                }
                return ticketingResult;
            } catch (Exception e) {
                e = e;
                e.printStackTrace();
                ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
                ticketingResult.setReaderCode(iArr[c]);
                StringBuilder sb = new StringBuilder("Failed voidBalance readerCode: ");
                String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                ticketingResult.setMessage(sb.append(string2).append(", Ex: ").append(e).toString());
                return ticketingResult;
            }
        } catch (Exception e2) {
            e = e2;
            c = 0;
        }
    }

    public final void redeemTicket(final Ticket lastCardFromApp, final int gate, final int quantity) {
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        if (this.redeemTicketJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV3.m382redeemTicket$lambda8(this.f$0, lastCardFromApp, gate, quantity);
            }
        });
    }

    public static final void m382redeemTicket$lambda8(MifareTicketingV3 mifareTicketingV3, Ticket ticket, int i, int i2) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "this$0");
        Intrinsics.checkNotNullParameter(ticket, "$lastCardFromApp");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV3$redeemTicket$1$1(mifareTicketingV3, ticket, i, i2, null), 1, null);
    }

    public final TicketingResult redeemTicketTask(Ticket lastCardFromApp, int gate, int quantity) {
        String cardUid;
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_REDEEM_TICKET);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            if (MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID && !findCard("redeemTicketTask", this.fTimeOut, ticketingResult)) {
                return ticketingResult;
            }
            if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
                if (this.lastCard.getCardUid().length() > 8 && MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID) {
                    cardUid = this.lastCard.getCardUid().substring(0, 8);
                    Intrinsics.checkNotNullExpressionValue(cardUid, "this as java.lang.String…ing(startIndex, endIndex)");
                } else {
                    cardUid = this.lastCard.getCardUid();
                }
                ApiGeneralResponse<Ticket> apiGeneralResponseRedeemTicket = this.lib.getApiUtils().redeemTicket(new CardRedeemTicketRequest(MTGlobalParam.INSTANCE.getMTerminaId(), cardUid, false, String.valueOf(quantity), String.valueOf(gate), 0L, 36, null));
                if (apiGeneralResponseRedeemTicket.getResponse().getCode() == 200) {
                    this.lastCard = apiGeneralResponseRedeemTicket.getData();
                    ticketingResult.setMessage(apiGeneralResponseRedeemTicket.getResponse().getMessage());
                    ticketingResult.setTicket(apiGeneralResponseRedeemTicket.getData());
                    ticketingResult.setCode(TicketingCode.NO_ERROR);
                    readerLib myReader = this.lib.getMyReader();
                    if (myReader != null) {
                        myReader.beep();
                    }
                } else {
                    ticketingResult.setReaderCode(apiGeneralResponseRedeemTicket.getResponse().getCode());
                    ticketingResult.setMessage(String.valueOf(apiGeneralResponseRedeemTicket.getDetails()));
                }
                return ticketingResult;
            }
            if (!validateLastCardUID(lastCardFromApp, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            if (Integer.parseInt(this.lastCard.getCardExpirity()) < this.cSessionId) {
                ticketingResult.setCode(TicketingCode.ERROR_CARD_EXPIRED);
                ticketingResult.setReaderCode(4111);
                ticketingResult.setMessage("Kartu Expired");
                return ticketingResult;
            }
            if (Integer.parseInt(this.lastCard.getTicketExpirity()) < this.cSessionId) {
                ticketingResult.setCode(TicketingCode.ERROR_TICKET_EXPIRED);
                ticketingResult.setReaderCode(4113);
                ticketingResult.setMessage("TICKET Expired");
                return ticketingResult;
            }
            this.lib.getCallback().onProcessRunnning("redeemTicketTask", "mddTicketingGateRedeems", "Try GateRedeems, kodeGate: " + gate + ", qty: " + quantity);
            mddMoneyLib mddLib = this.lib.getMddLib();
            Intrinsics.checkNotNull(mddLib);
            if (!mddLib.mddTicketingGateRedeems(gate, quantity, this.cSessionId, iArr)) {
                ticketingResult.setCode(TicketingCode.ERROR_REDEEM_TICKET);
                ticketingResult.setReaderCode(iArr[0]);
                String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                ticketingResult.setMessage(Intrinsics.stringPlus("Error Redeem Ticket 0x", string));
                return ticketingResult;
            }
            this.lib.getCallback().onProcessRunnning("redeemTicketTask", "mddTicketingGateRedeems", "Success");
            raiseAppTrxCounter("redeemTicketTask", iArr);
            ticketingResult.setCode(TicketingCode.NO_ERROR);
            readerLib myReader2 = this.lib.getMyReader();
            if (myReader2 != null) {
                myReader2.beep();
            }
            return ticketingResult;
        } catch (Exception e) {
            e.printStackTrace();
            ticketingResult.setCode(TicketingCode.ERROR_REDEEM_TICKET);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed redeemTicket readerCode: ");
            String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string2).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }

    public final void redeemMultiTicket(final Ticket lastCardFromApp) {
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        if (this.redeemTicketJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV3.m381redeemMultiTicket$lambda9(this.f$0, lastCardFromApp);
            }
        });
    }

    public static final void m381redeemMultiTicket$lambda9(MifareTicketingV3 mifareTicketingV3, Ticket ticket) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "this$0");
        Intrinsics.checkNotNullParameter(ticket, "$lastCardFromApp");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV3$redeemMultiTicket$1$1(mifareTicketingV3, ticket, null), 1, null);
    }

    public final TicketingResult redeemMultiTicketTask(Ticket lastCardFromApp) {
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_REDEEM_TICKET);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            if (!findCard("redeemMultiTicketTask", this.fTimeOut, ticketingResult) || !validateLastCardUID(lastCardFromApp, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            if (Integer.parseInt(this.lastCard.getCardExpirity()) < this.cSessionId) {
                ticketingResult.setCode(TicketingCode.ERROR_CARD_EXPIRED);
                ticketingResult.setReaderCode(4111);
                ticketingResult.setMessage("Kartu Expired");
                return ticketingResult;
            }
            if (Integer.parseInt(this.lastCard.getTicketExpirity()) < this.cSessionId) {
                ticketingResult.setCode(TicketingCode.ERROR_TICKET_EXPIRED);
                ticketingResult.setReaderCode(4113);
                ticketingResult.setMessage("TICKET Expired");
                return ticketingResult;
            }
            for (Gate gate : this.lastCard.getListGate()) {
                this.lib.getCallback().onProcessRunnning("redeemMultiTicketTask", "mddTicketingGateRedeems", "Try GateRedeems, kodeGate: " + gate.getKodeGate() + ", qty: " + gate.getQuantity());
                mddMoneyLib mddLib = this.lib.getMddLib();
                Intrinsics.checkNotNull(mddLib);
                if (!mddLib.mddTicketingGateRedeems(gate.getKodeGate(), gate.getQuantity(), this.cSessionId, iArr)) {
                    ticketingResult.setCode(TicketingCode.ERROR_REDEEM_TICKET);
                    ticketingResult.setReaderCode(iArr[0]);
                    String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                    ticketingResult.setMessage(Intrinsics.stringPlus("Error Redeem Ticket 0x", string));
                    return ticketingResult;
                }
                this.lib.getCallback().onProcessRunnning("redeemMultiTicketTask", "mddTicketingGateRedeems", "Success", "kodeGate: " + gate.getKodeGate() + ", qty: " + gate.getQuantity());
            }
            Ticket ticket = this.lastCard;
            ticket.setListDataTicketRedeemed(ticket.getListGate());
            ticketingResult.setTicket(this.lastCard);
            raiseAppTrxCounter("redeemMultiTicketTask", iArr);
            ticketingResult.setCode(TicketingCode.NO_ERROR);
            readerLib myReader = this.lib.getMyReader();
            if (myReader != null) {
                myReader.beep();
            }
            return ticketingResult;
        } catch (Exception e) {
            e.printStackTrace();
            ticketingResult.setCode(TicketingCode.ERROR_REDEEM_TICKET);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed redeemTicket readerCode: ");
            String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string2).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }

    public final void deductBalanceCard(final Ticket lastCardFromApp, final int deductAmount) {
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        if (this.deductBalanceCardJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV3.m375deductBalanceCard$lambda11(this.f$0, lastCardFromApp, deductAmount);
            }
        });
    }

    public static final void m375deductBalanceCard$lambda11(MifareTicketingV3 mifareTicketingV3, Ticket ticket, int i) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "this$0");
        Intrinsics.checkNotNullParameter(ticket, "$lastCardFromApp");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV3$deductBalanceCard$1$1(mifareTicketingV3, ticket, i, null), 1, null);
    }

    public final TicketingResult deductBalanceCardTask(Ticket lastCardFromApp, int amount) {
        char c;
        TicketingResult ticketingResult;
        String cardUid;
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        TicketingResult ticketingResult2 = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult2.setCode(TicketingCode.ERROR_DEDUCT_BALANCE);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            if (MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID && !findCard("deductBalanceCardTask", this.fTimeOut, ticketingResult2)) {
                return ticketingResult2;
            }
            if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
                if (this.lastCard.getCardUid().length() > 8 && MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID) {
                    cardUid = this.lastCard.getCardUid().substring(0, 8);
                    Intrinsics.checkNotNullExpressionValue(cardUid, "this as java.lang.String…ing(startIndex, endIndex)");
                } else {
                    cardUid = this.lastCard.getCardUid();
                }
                lastCardFromApp.setCardUid(cardUid);
                lastCardFromApp.setAmount(amount);
                lastCardFromApp.setTerminal(MTGlobalParam.INSTANCE.getMTerminaId());
                ApiGeneralResponse<Ticket> apiGeneralResponseDeductBalance = this.lib.getApiUtils().deductBalance(lastCardFromApp);
                if (apiGeneralResponseDeductBalance.getResponse().getCode() == 200) {
                    this.lastCard = apiGeneralResponseDeductBalance.getData();
                    ticketingResult2.setMessage(apiGeneralResponseDeductBalance.getResponse().getMessage());
                    ticketingResult2.setTicket(apiGeneralResponseDeductBalance.getData());
                    ticketingResult2.setCode(TicketingCode.NO_ERROR);
                    readerLib myReader = this.lib.getMyReader();
                    if (myReader != null) {
                        myReader.beep();
                    }
                } else {
                    ticketingResult2.setReaderCode(apiGeneralResponseDeductBalance.getResponse().getCode());
                    ticketingResult2.setMessage(String.valueOf(apiGeneralResponseDeductBalance.getDetails()));
                }
                return ticketingResult2;
            }
            if (!validateLastCardUID(lastCardFromApp, ticketingResult2)) {
                return ticketingResult2;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult2.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult2.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult2.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult2;
            }
            if (Integer.parseInt(this.lastCard.getCardExpirity()) < this.cSessionId) {
                ticketingResult2.setCode(TicketingCode.ERROR_CARD_EXPIRED);
                ticketingResult2.setReaderCode(4111);
                ticketingResult2.setMessage("Kartu Expired");
                return ticketingResult2;
            }
            String[] strArr = new String[1];
            int[] iArr2 = new int[1];
            this.lib.getCallback().onProcessRunnning("deductBalanceCardTask", "mddTicketingDeductJNI", Intrinsics.stringPlus("Try Deduct ", Integer.valueOf(amount)));
            mddMoneyLib mddLib = this.lib.getMddLib();
            Intrinsics.checkNotNull(mddLib);
            c = 0;
            ticketingResult = ticketingResult2;
            try {
                if (!mddLib.mddTicketingDeductJNI(this.cSessionId, amount, iArr2, strArr, iArr)) {
                    ticketingResult.setCode(TicketingCode.ERROR_DEDUCT_BALANCE);
                    ticketingResult.setReaderCode(iArr[0]);
                    StringBuilder sbAppend = new StringBuilder("ERROR Deduct Balance, rBalance: ").append(iArr2[0]).append(", rReport: ").append((Object) strArr[0]).append(", rc: ");
                    String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                    ticketingResult.setMessage(sbAppend.append(string).toString());
                    return ticketingResult;
                }
                this.lib.getCallback().onProcessRunnning("deductBalanceCardTask", "mddTicketingDeductJNI", "Success", "LastBalance " + iArr2[0] + ", Report: " + ((Object) strArr[0]));
                int balance = this.lastCard.getBalance() - amount;
                int i = iArr2[0];
                if (balance != i) {
                    ticketingResult.setCode(TicketingCode.ERROR_DEDUCT_BALANCE);
                    ticketingResult.setReaderCode(iArr[0]);
                    ticketingResult.setMessage("ERROR missMatchBalance After Deduct expected " + (this.lastCard.getBalance() - amount) + ", result = " + iArr2[0]);
                    return ticketingResult;
                }
                this.lastCard.setBalance(i);
                this.lastCard.setReport(String.valueOf(strArr[0]));
                ticketingResult.setTicket(this.lastCard);
                raiseAppTrxCounter("deductBalanceCardTask", iArr);
                ticketingResult.setCode(TicketingCode.NO_ERROR);
                readerLib myReader2 = this.lib.getMyReader();
                if (myReader2 != null) {
                    myReader2.beep();
                }
                return ticketingResult;
            } catch (Exception e) {
                e = e;
                e.printStackTrace();
                ticketingResult.setCode(TicketingCode.ERROR_DEDUCT_BALANCE);
                ticketingResult.setReaderCode(iArr[c]);
                StringBuilder sb = new StringBuilder("Failed deductBalance readerCode: ");
                String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                ticketingResult.setMessage(sb.append(string2).append(", Ex: ").append(e).toString());
                return ticketingResult;
            }
        } catch (Exception e2) {
            e = e2;
            c = 0;
            ticketingResult = ticketingResult2;
        }
    }

    public final void refundCard(final Ticket lastCardFromApp, final boolean cashOutOnly) {
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        if (this.refundCardJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV3.m383refundCard$lambda12(this.f$0, lastCardFromApp, cashOutOnly);
            }
        });
    }

    public static final void m383refundCard$lambda12(MifareTicketingV3 mifareTicketingV3, Ticket ticket, boolean z) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "this$0");
        Intrinsics.checkNotNullParameter(ticket, "$lastCardFromApp");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV3$refundCard$1$1(mifareTicketingV3, ticket, z, null), 1, null);
    }

    public final TicketingResult refundCardTask(Ticket lastCardFromApp, boolean cashOutOnly) {
        String cardUid;
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_REFUND_CARD);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            if (MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID && !findCard("refundCardTask", this.fTimeOut, ticketingResult)) {
                return ticketingResult;
            }
            if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
                if (this.lastCard.getCardUid().length() > 8 && MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID) {
                    cardUid = this.lastCard.getCardUid().substring(0, 8);
                    Intrinsics.checkNotNullExpressionValue(cardUid, "this as java.lang.String…ing(startIndex, endIndex)");
                } else {
                    cardUid = this.lastCard.getCardUid();
                }
                lastCardFromApp.setCardUid(cardUid);
                lastCardFromApp.setCashOutOnly(cashOutOnly);
                lastCardFromApp.setTerminal(MTGlobalParam.INSTANCE.getMTerminaId());
                ApiGeneralResponse<Ticket> apiGeneralResponseRefundCard = this.lib.getApiUtils().refundCard(lastCardFromApp);
                if (apiGeneralResponseRefundCard.getResponse().getCode() == 200) {
                    this.lastCard = apiGeneralResponseRefundCard.getData();
                    ticketingResult.setMessage(apiGeneralResponseRefundCard.getResponse().getMessage());
                    ticketingResult.setTicket(apiGeneralResponseRefundCard.getData());
                    ticketingResult.setCode(TicketingCode.NO_ERROR);
                    readerLib myReader = this.lib.getMyReader();
                    if (myReader != null) {
                        myReader.beep();
                    }
                } else {
                    ticketingResult.setReaderCode(apiGeneralResponseRefundCard.getResponse().getCode());
                    ticketingResult.setMessage(String.valueOf(apiGeneralResponseRefundCard.getDetails()));
                }
                return ticketingResult;
            }
            if (!validateLastCardUID(lastCardFromApp, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            if (!cashOutOnly) {
                this.lib.getCallback().onProcessRunnning("refundCardTask", "mddTicketingSetCardType", "Try Set Card Type 5 / Refund");
                mddMoneyLib mddLib = this.lib.getMddLib();
                Intrinsics.checkNotNull(mddLib);
                if (!mddLib.mddTicketingSetCardType(5, iArr)) {
                    MifareTicketingCallback callback = this.lib.getCallback();
                    String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                    String upperCase = string.toUpperCase(Locale.ROOT);
                    Intrinsics.checkNotNullExpressionValue(upperCase, "this as java.lang.String).toUpperCase(Locale.ROOT)");
                    callback.onProcessRunnning("refundCardTask", "mddTicketingSetCardType", Intrinsics.stringPlus("Error ", StringsKt.padStart(upperCase, 4, '0')));
                    mddMoneyLib mddLib2 = this.lib.getMddLib();
                    Intrinsics.checkNotNull(mddLib2);
                    mddLib2.mddTicketingSetCardType(5, iArr);
                }
                this.lastCard.setCardType(5);
            }
            this.lib.getCallback().onProcessRunnning("refundCardTask", "mddTicketingCardResetBalance", Intrinsics.stringPlus("Try Reset Balance, cashOutOnly = ", Boolean.valueOf(cashOutOnly)));
            mddMoneyLib mddLib3 = this.lib.getMddLib();
            Intrinsics.checkNotNull(mddLib3);
            if (!mddLib3.mddTicketingCardResetBalance(iArr)) {
                MifareTicketingCallback callback2 = this.lib.getCallback();
                String string2 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                String upperCase2 = string2.toUpperCase(Locale.ROOT);
                Intrinsics.checkNotNullExpressionValue(upperCase2, "this as java.lang.String).toUpperCase(Locale.ROOT)");
                callback2.onProcessRunnning("refundCardTask", "mddTicketingCardResetBalance", Intrinsics.stringPlus("Error ", StringsKt.padStart(upperCase2, 4, '0')));
                if (cashOutOnly) {
                    ticketingResult.setCode(TicketingCode.ERROR_REFUND_CARD);
                    ticketingResult.setReaderCode(iArr[0]);
                    String string3 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string3, "toString(this, checkRadix(radix))");
                    ticketingResult.setMessage(Intrinsics.stringPlus("Reset Balance Error ", string3));
                    return ticketingResult;
                }
            }
            if (!cashOutOnly) {
                this.lib.getCallback().onProcessRunnning("refundCardTask", "mddTicketingGetClear", "Try Clear Gate");
                mddMoneyLib mddLib4 = this.lib.getMddLib();
                Intrinsics.checkNotNull(mddLib4);
                if (!mddLib4.mddTicketingGetClear(iArr)) {
                    MifareTicketingCallback callback3 = this.lib.getCallback();
                    String string4 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string4, "toString(this, checkRadix(radix))");
                    String upperCase3 = string4.toUpperCase(Locale.ROOT);
                    Intrinsics.checkNotNullExpressionValue(upperCase3, "this as java.lang.String).toUpperCase(Locale.ROOT)");
                    callback3.onProcessRunnning("refundCardTask", "mddTicketingGetClear", Intrinsics.stringPlus("Error ", StringsKt.padStart(upperCase3, 4, '0')));
                }
                this.lib.getCallback().onProcessRunnning("refundCardTask", "mddTicketingCardSetDeposit", "Try Set Deposit 0");
                mddMoneyLib mddLib5 = this.lib.getMddLib();
                Intrinsics.checkNotNull(mddLib5);
                if (!mddLib5.mddTicketingCardSetDeposit(0, iArr)) {
                    MifareTicketingCallback callback4 = this.lib.getCallback();
                    String string5 = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string5, "toString(this, checkRadix(radix))");
                    String upperCase4 = string5.toUpperCase(Locale.ROOT);
                    Intrinsics.checkNotNullExpressionValue(upperCase4, "this as java.lang.String).toUpperCase(Locale.ROOT)");
                    callback4.onProcessRunnning("refundCardTask", "mddTicketingCardSetDeposit", Intrinsics.stringPlus("Error ", StringsKt.padStart(upperCase4, 4, '0')));
                    mddMoneyLib mddLib6 = this.lib.getMddLib();
                    Intrinsics.checkNotNull(mddLib6);
                    mddLib6.mddTicketingCardSetDeposit(0, iArr);
                }
            }
            raiseAppTrxCounter("refundCardTask", iArr);
            ticketingResult.setTicket(this.lastCard);
            ticketingResult.setCode(TicketingCode.NO_ERROR);
            readerLib myReader2 = this.lib.getMyReader();
            if (myReader2 != null) {
                myReader2.beep();
            }
            return ticketingResult;
        } catch (Exception e) {
            e.printStackTrace();
            ticketingResult.setCode(TicketingCode.ERROR_REFUND_CARD);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed refundCard readerCode: ");
            String string6 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string6, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string6).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }

    public final void refundDepositBalanceCard(final Ticket lastCardFromApp, final int amount) {
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        if (this.refundDepositBalanceCardJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV3.m384refundDepositBalanceCard$lambda13(this.f$0, lastCardFromApp, amount);
            }
        });
    }

    public static final void m384refundDepositBalanceCard$lambda13(MifareTicketingV3 mifareTicketingV3, Ticket ticket, int i) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "this$0");
        Intrinsics.checkNotNullParameter(ticket, "$lastCardFromApp");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV3$refundDepositBalanceCard$1$1(mifareTicketingV3, ticket, i, null), 1, null);
    }

    public final TicketingResult refundDepositBalanceCardTask(Ticket lastCardFromApp, int amount) {
        char c;
        String cardUid;
        Intrinsics.checkNotNullParameter(lastCardFromApp, "lastCardFromApp");
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_REFUND_DEPOSIT_BALANCE_CARD);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            int[] iArr2 = {this.lastCard.getBalance()};
            this.lib.getCallback().onProcessRunnning("refundDepositBalanceCardTask", "refundDepositBalance", "Try Refund deposit balance amount " + amount + ", balance " + iArr2[0]);
            if (MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID && !findCard("refundDepositBalanceCardTask", this.fTimeOut, ticketingResult)) {
                return ticketingResult;
            }
            if (MTGlobalParam.INSTANCE.getMEnableServerBinding()) {
                if (this.lastCard.getCardUid().length() > 8 && MTGlobalParam.INSTANCE.getMMediaType() == MDDMediaType.RFID) {
                    cardUid = this.lastCard.getCardUid().substring(0, 8);
                    Intrinsics.checkNotNullExpressionValue(cardUid, "this as java.lang.String…ing(startIndex, endIndex)");
                } else {
                    cardUid = this.lastCard.getCardUid();
                }
                lastCardFromApp.setCardUid(cardUid);
                lastCardFromApp.setTopupAmount(amount);
                lastCardFromApp.setTerminal(MTGlobalParam.INSTANCE.getMTerminaId());
                ApiGeneralResponse<Ticket> apiGeneralResponse = this.lib.getApiUtils().topUpBalance(lastCardFromApp);
                if (apiGeneralResponse.getResponse().getCode() == 200) {
                    this.lastCard = apiGeneralResponse.getData();
                    ticketingResult.setMessage(apiGeneralResponse.getResponse().getMessage());
                    ticketingResult.setTicket(apiGeneralResponse.getData());
                    ticketingResult.setCode(TicketingCode.NO_ERROR);
                    readerLib myReader = this.lib.getMyReader();
                    if (myReader != null) {
                        myReader.beep();
                    }
                } else {
                    ticketingResult.setReaderCode(apiGeneralResponse.getResponse().getCode());
                    ticketingResult.setMessage(String.valueOf(apiGeneralResponse.getDetails()));
                }
                return ticketingResult;
            }
            if (!validateLastCardUID(lastCardFromApp, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            String[] strArr = new String[1];
            mddMoneyLib mddLib = this.lib.getMddLib();
            Intrinsics.checkNotNull(mddLib);
            c = 0;
            try {
                if (!mddLib.mddTicketingBalanceTopupJNI(this.cSessionId, amount, iArr2, strArr, iArr)) {
                    ticketingResult.setCode(TicketingCode.ERROR_REFUND_CARD);
                    ticketingResult.setReaderCode(iArr[0]);
                    String string = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                    ticketingResult.setMessage(Intrinsics.stringPlus("Reset Balance Error ", string));
                    return ticketingResult;
                }
                this.lib.getCallback().onProcessRunnning("refundDepositBalanceCardTask", "refundDepositBalance", "Success", "LastBalance " + iArr2[0] + ", Report: " + ((Object) strArr[0]));
                this.lastCard.setBalance(iArr2[0]);
                this.lastCard.setReport(String.valueOf(strArr[0]));
                ticketingResult.setTicket(this.lastCard);
                raiseAppTrxCounter("refundDepositBalanceCardTask", iArr);
                ticketingResult.setCode(TicketingCode.NO_ERROR);
                readerLib myReader2 = this.lib.getMyReader();
                if (myReader2 != null) {
                    myReader2.beep();
                }
                return ticketingResult;
            } catch (Exception e) {
                e = e;
                e.printStackTrace();
                ticketingResult.setCode(TicketingCode.ERROR_REFUND_DEPOSIT_BALANCE_CARD);
                ticketingResult.setReaderCode(iArr[c]);
                StringBuilder sb = new StringBuilder("Failed refundDepositBalanceCard readerCode: ");
                String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                ticketingResult.setMessage(sb.append(string2).append(", Ex: ").append(e).toString());
                return ticketingResult;
            }
        } catch (Exception e2) {
            e = e2;
            c = 0;
        }
    }

    public final void readMifareCardAllBlock() {
        if (this.readMifareCardAllBlockJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV3.m380readMifareCardAllBlock$lambda14(this.f$0);
            }
        });
    }

    public static final void m380readMifareCardAllBlock$lambda14(MifareTicketingV3 mifareTicketingV3) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "this$0");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV3$readMifareCardAllBlock$1$1(mifareTicketingV3, null), 1, null);
    }

    public final TicketingResult readMifareCardAllBlockTask() {
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_UNKNOWN);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int i = 1;
        int[] iArr = new int[1];
        try {
            LinkedHashMap linkedHashMap = new LinkedHashMap();
            if (!findCard("readMifareCardAllBlockTask", this.fTimeOut, ticketingResult)) {
                return ticketingResult;
            }
            byte[] bArr = new byte[16];
            byte[] bArr2 = new byte[16];
            byte[] bArr3 = {-1, -1, -1, -1, -1, -1};
            byte[] bArr4 = new byte[16];
            int i2 = 1;
            while (i2 < 63) {
                int i3 = i2 + 1;
                MifareTicketingCallback callback = this.lib.getCallback();
                String[] strArr = new String[i];
                strArr[0] = "AUTH BLOCK[" + i2 + ']';
                callback.onProcessRunnning("readMifareCardAllBlockTask", "mifareAuth", strArr);
                readerLib myReader = this.lib.getMyReader();
                Intrinsics.checkNotNull(myReader);
                byte[] bArr5 = bArr2;
                int i4 = i2;
                byte[] bArr6 = bArr4;
                byte[] bArr7 = bArr3;
                if (myReader.mifareAuth(bArr2[0], (byte) 0, bArr3, (byte) 6, bArr6, (byte) 16, iArr)) {
                    this.lib.getCallback().onProcessRunnning("readMifareCardAllBlockTask", "mifareRead", Intrinsics.stringPlus("TRY READ BLOCK ", Integer.valueOf(i4)));
                    readerLib myReader2 = this.lib.getMyReader();
                    Intrinsics.checkNotNull(myReader2);
                    byte b = (byte) i4;
                    if (myReader2.mifareRead(b, bArr, iArr)) {
                        this.lib.getCallback().onProcessRunnning("readMifareCardAllBlockTask", "mifareRead", "READ BLOCK[" + i4 + "] -> " + ((Object) utilsLib.ByteArrayToHexString(bArr)));
                        linkedHashMap.put(Byte.valueOf(b), bArr.clone());
                        bArr4 = bArr6;
                        bArr3 = bArr7;
                        i = 1;
                        i2 = i3;
                        bArr2 = bArr5;
                    }
                }
                return ticketingResult;
            }
            readerLib myReader3 = this.lib.getMyReader();
            if (myReader3 != null) {
                myReader3.beep();
            }
            return ticketingResult;
        } catch (Exception e) {
            e.printStackTrace();
            ticketingResult.setCode(TicketingCode.ERROR_UNKNOWN);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed readerCode: ");
            String string = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }

    public final void multiBinding(final boolean cardValidation, final List<Ticket> listCard, final long delayError) {
        Intrinsics.checkNotNullParameter(listCard, "listCard");
        if (this.multiBindingJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV3.m378multiBinding$lambda15(this.f$0, cardValidation, listCard, delayError);
            }
        });
    }

    public static final void m378multiBinding$lambda15(MifareTicketingV3 mifareTicketingV3, boolean z, List list, long j) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV3, "this$0");
        Intrinsics.checkNotNullParameter(list, "$listCard");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV3$multiBinding$1$1(mifareTicketingV3, z, list, j, null), 1, null);
    }

    public final java.lang.Object multiBindingTask(boolean r43, java.util.List<id.mdd.mifare_mdd_lib.model.Ticket> r44, long r45, kotlin.coroutines.Continuation<? super id.mdd.mifare_mdd_lib.model.TicketingResult> r47) throws java.lang.Throwable {
        throw new UnsupportedOperationException("Method not decompiled: id.mdd.mifare_mdd_lib.MifareTicketingV3.multiBindingTask(boolean, java.util.List, long, kotlin.coroutines.Continuation):java.lang.Object");
    }

    public final java.lang.Object waitConfirmation(java.lang.String r10, int r11, java.lang.String r12, kotlin.coroutines.Continuation<? super java.lang.Boolean> r13) {
        throw new UnsupportedOperationException("Method not decompiled: id.mdd.mifare_mdd_lib.MifareTicketingV3.waitConfirmation(java.lang.String, int, java.lang.String, kotlin.coroutines.Continuation):java.lang.Object");
    }
}
