package com.archvizon.service.interfaces;

import com.archvizon.dto.request.CreateChangeOrderRequest;
import com.archvizon.dto.request.RecordPaymentRequest;
import com.archvizon.dto.request.RespondChangeOrderRequest;
import com.archvizon.entity.ChangeOrder;
import com.archvizon.entity.User;

import java.util.Map;

public interface ChangeOrderService {

    Map<String, Object> getProjectChangeOrders(User user, String projectId);

    Map<String, Object> createChangeOrder(User user, String projectId, CreateChangeOrderRequest request);

    Map<String, Object> respondToChangeOrder(User user, String changeOrderId, RespondChangeOrderRequest request);

    ChangeOrder recordPayment(User user, String changeOrderId, RecordPaymentRequest request);

    Map<String, Object> createStripeCheckoutSession(User user, String changeOrderId, String successUrl, String cancelUrl);

    Map<String, Object> handleStripeWebhook(byte[] rawBody, String signatureHeader);
}
