package comparator;

import model.Order;

import java.util.Comparator;

public class BidOrderComparator implements Comparator<Order> {
    @Override
    public int compare(Order o1, Order o2) {
        int priceCmp = Integer.compare(o2.getPrice(), o1.getPrice()); // decrescente
        if (priceCmp != 0) {
            return priceCmp;
        }
        return Long.compare(o1.getTimestamp(), o2.getTimestamp()); // più vecchio prima
    }
}
