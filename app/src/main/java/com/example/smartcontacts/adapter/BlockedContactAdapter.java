package com.example.smartcontacts.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.smartcontacts.databinding.ItemBlockedNumberBinding;
import com.example.smartcontacts.model.BlockedContactModel;

import java.util.Objects;

/**
 * RecyclerView adapter displaying the in-app blocked numbers list with Unblock actions.
 */
public class BlockedContactAdapter
        extends ListAdapter<BlockedContactModel, BlockedContactAdapter.BlockedViewHolder> {

    public interface OnBlockedActionListener {
        void onBlockedItemClick(@NonNull BlockedContactModel item);

        void onUnblockClick(@NonNull BlockedContactModel item);
    }

    private final OnBlockedActionListener listener;

    private static final DiffUtil.ItemCallback<BlockedContactModel> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<BlockedContactModel>() {
                @Override
                public boolean areItemsTheSame(
                        @NonNull BlockedContactModel oldItem,
                        @NonNull BlockedContactModel newItem
                ) {
                    return Objects.equals(oldItem.getPhoneNumber(), newItem.getPhoneNumber());
                }

                @Override
                public boolean areContentsTheSame(
                        @NonNull BlockedContactModel oldItem,
                        @NonNull BlockedContactModel newItem
                ) {
                    return Objects.equals(oldItem.getDisplayName(), newItem.getDisplayName())
                            && Objects.equals(oldItem.getReportReason(), newItem.getReportReason())
                            && oldItem.getBlockedAtMillis() == newItem.getBlockedAtMillis();
                }
            };

    public BlockedContactAdapter(@NonNull OnBlockedActionListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    @NonNull
    @Override
    public BlockedViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemBlockedNumberBinding binding = ItemBlockedNumberBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new BlockedViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull BlockedViewHolder holder, int position) {
        holder.bind(getItem(position));
    }

    class BlockedViewHolder extends RecyclerView.ViewHolder {
        private final ItemBlockedNumberBinding binding;

        BlockedViewHolder(@NonNull ItemBlockedNumberBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull BlockedContactModel item) {
            binding.tvBlockedTitle.setText(item.getTitle());

            boolean hasSeparateName = !TextUtils.isEmpty(item.getDisplayName());
            binding.tvBlockedPhone.setVisibility(hasSeparateName ? View.VISIBLE : View.GONE);
            binding.tvBlockedPhone.setText(item.getPhoneNumber());

            boolean hasReason = !TextUtils.isEmpty(item.getReportReason());
            binding.tvBlockedReason.setVisibility(hasReason ? View.VISIBLE : View.GONE);
            binding.tvBlockedReason.setText(item.getReportReason());

            binding.getRoot().setOnClickListener(v -> listener.onBlockedItemClick(item));
            binding.btnUnblock.setOnClickListener(v -> listener.onUnblockClick(item));
        }
    }
}
