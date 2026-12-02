package db_bowling.reservation.service;
public final class ReservationException extends RuntimeException {
    private final String code;
    public ReservationException(String code,String message){super(message);this.code=code;}
    public String code(){return code;}
}
